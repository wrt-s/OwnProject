package com.wrt.excel.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wrt.excel.order.entity.FamilyMemberLocation;
import com.wrt.excel.order.entity.FamilyMemberLocationTrail;
import com.wrt.excel.order.entity.User;
import com.wrt.excel.order.mapper.FamilyMemberLocationTrailMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 家人位置足迹：符合条件则追加；5 分钟内且位移不到约 80 米则更新原记录。
 * 精度差于约 100 米不写入。默认只保留最近 30 天。
 */
@Slf4j
@Service
public class FamilyMemberLocationTrailService {

    public static final ZoneId ZONE = FamilyMemberLocationService.ZONE;
    public static final int RETENTION_DAYS = 30;

    /** 精度差于约 100 米不写入足迹 */
    private static final double MAX_ACCURACY_M = 100.0;
    /** 5 分钟内几乎未移动则合并为一条 */
    private static final long MERGE_WINDOW_SECONDS = 5 * 60;
    private static final double MERGE_DISTANCE_M = 80.0;

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATETIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    @Autowired
    private FamilyMemberLocationTrailMapper trailMapper;

    /**
     * 上报成功后尝试写入足迹。失败不影响位置上报本身。
     */
    public void recordAfterReport(User user, FamilyMemberLocation saved, String locStatus) {
        if (user == null || saved == null) return;
        if ("coarse_rejected".equals(locStatus)) return;
        if (saved.getLat() == null || saved.getLng() == null) return;
        Double acc = saved.getAccuracy();
        if (acc == null || acc <= 0 || acc > MAX_ACCURACY_M) return;

        Long familyId = saved.getFamilyId() != null ? saved.getFamilyId()
                : (user.getFamilyId() != null ? user.getFamilyId() : AuthService.DEFAULT_FAMILY_ID);
        Long userId = saved.getUserId() != null ? saved.getUserId() : user.getId();
        if (familyId == null || userId == null) return;

        LocalDateTime now = LocalDateTime.now(ZONE);
        FamilyMemberLocationTrail last = trailMapper.selectOne(new LambdaQueryWrapper<FamilyMemberLocationTrail>()
                .eq(FamilyMemberLocationTrail::getFamilyId, familyId)
                .eq(FamilyMemberLocationTrail::getUserId, userId)
                .orderByDesc(FamilyMemberLocationTrail::getRecordedAt)
                .last("LIMIT 1"));

        boolean merge = false;
        if (last != null && last.getRecordedAt() != null
                && last.getLat() != null && last.getLng() != null) {
            long seconds = Duration.between(last.getRecordedAt(), now).getSeconds();
            if (seconds >= 0 && seconds <= MERGE_WINDOW_SECONDS) {
                double moved = FamilyMemberLocationService.haversineMeters(
                        last.getLat(), last.getLng(), saved.getLat(), saved.getLng());
                if (moved < MERGE_DISTANCE_M) {
                    merge = true;
                }
            }
        }

        try {
            if (merge) {
                last.setNickname(firstText(saved.getNickname(), user.getNickname(), last.getNickname()));
                last.setRole(firstText(saved.getRole(), user.normalizedRole(), last.getRole()));
                last.setLat(saved.getLat());
                last.setLng(saved.getLng());
                last.setAccuracy(saved.getAccuracy());
                if (StringUtils.hasText(saved.getPlaceName())) last.setPlaceName(saved.getPlaceName());
                if (StringUtils.hasText(saved.getStreet())) last.setStreet(saved.getStreet());
                if (StringUtils.hasText(saved.getAddress())) last.setAddress(saved.getAddress());
                last.setRecordedAt(now);
                last.setUpdatedAt(now);
                trailMapper.updateById(last);
            } else {
                FamilyMemberLocationTrail row = new FamilyMemberLocationTrail();
                row.setFamilyId(familyId);
                row.setUserId(userId);
                row.setNickname(firstText(saved.getNickname(), user.getNickname(), null));
                row.setRole(firstText(saved.getRole(), user.normalizedRole(), null));
                row.setLat(saved.getLat());
                row.setLng(saved.getLng());
                row.setAccuracy(saved.getAccuracy());
                row.setPlaceName(saved.getPlaceName());
                row.setStreet(saved.getStreet());
                row.setAddress(saved.getAddress());
                row.setRecordedAt(now);
                row.setCreatedAt(now);
                row.setUpdatedAt(now);
                trailMapper.insert(row);
            }
        } catch (Exception e) {
            log.warn("写入足迹失败 userId={}: {}", userId, e.toString());
        }
    }

    /**
     * 按天查询同一家庭的足迹。day 为空则取当天（Asia/Shanghai）。
     * 可选 userId 须属于同一家庭，否则忽略。
     */
    public Map<String, Object> listTrail(Long familyId, Long viewerUserId, LocalDate day, Long filterUserId) {
        cleanExpiredQuietly();

        Long fid = familyId != null ? familyId : AuthService.DEFAULT_FAMILY_ID;
        LocalDate today = LocalDate.now(ZONE);
        LocalDate minDay = today.minusDays(RETENTION_DAYS - 1L);
        LocalDate qDay = day != null ? day : today;
        if (qDay.isAfter(today)) qDay = today;
        if (qDay.isBefore(minDay)) qDay = minDay;

        Long uid = filterUserId;
        if (uid != null && viewerUserId != null && !Objects.equals(uid, viewerUserId)) {
            // 仅允许筛选同一家庭成员；具体校验由调用方完成，这里仍按传入 userId 查
        }

        LocalDateTime start = qDay.atStartOfDay();
        LocalDateTime end = qDay.plusDays(1).atStartOfDay();
        LambdaQueryWrapper<FamilyMemberLocationTrail> qw = new LambdaQueryWrapper<FamilyMemberLocationTrail>()
                .eq(FamilyMemberLocationTrail::getFamilyId, fid)
                .ge(FamilyMemberLocationTrail::getRecordedAt, start)
                .lt(FamilyMemberLocationTrail::getRecordedAt, end);
        if (uid != null) {
            qw.eq(FamilyMemberLocationTrail::getUserId, uid);
        }
        qw.orderByAsc(FamilyMemberLocationTrail::getRecordedAt)
                .orderByAsc(FamilyMemberLocationTrail::getId);

        List<FamilyMemberLocationTrail> rows = trailMapper.selectList(qw);
        List<Map<String, Object>> points = new ArrayList<>();
        if (rows != null) {
            for (FamilyMemberLocationTrail row : rows) {
                points.add(toView(row, viewerUserId));
            }
        }

        LocalDateTime since = minDay.atStartOfDay();
        List<LocalDate> days = (uid != null)
                ? trailMapper.listDistinctDaysByUser(fid, uid, since)
                : trailMapper.listDistinctDays(fid, since);
        List<String> dayList = new ArrayList<>();
        if (days != null) {
            for (LocalDate d : days) {
                if (d != null && !d.isBefore(minDay) && !d.isAfter(today)) {
                    dayList.add(d.format(DATE_FMT));
                }
            }
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("day", qDay.format(DATE_FMT));
        data.put("dayLabel", qDay.equals(today) ? "今天" : qDay.format(DATE_FMT));
        data.put("timezone", ZONE.getId());
        data.put("minDay", minDay.format(DATE_FMT));
        data.put("maxDay", today.format(DATE_FMT));
        data.put("retentionDays", RETENTION_DAYS);
        data.put("selfUserId", viewerUserId);
        data.put("familyId", fid);
        data.put("filterUserId", uid);
        data.put("days", dayList);
        data.put("points", points);
        data.put("count", points.size());
        return data;
    }

    public boolean isFamilyMember(List<User> familyUsers, Long userId) {
        if (userId == null || familyUsers == null) return false;
        for (User u : familyUsers) {
            if (u != null && Objects.equals(u.getId(), userId)) return true;
        }
        return false;
    }

    /** 每天 03:15（Asia/Shanghai）清理 30 天前足迹 */
    @Scheduled(cron = "0 15 3 * * ?", zone = "Asia/Shanghai")
    public void cleanExpiredScheduled() {
        int n = cleanExpired();
        if (n > 0) {
            log.info("清理过期位置足迹完成，删除 {} 条记录", n);
        }
    }

    public int cleanExpired() {
        LocalDateTime cutoff = LocalDateTime.now(ZONE).minusDays(RETENTION_DAYS);
        try {
            int deleted = trailMapper.delete(new LambdaQueryWrapper<FamilyMemberLocationTrail>()
                    .lt(FamilyMemberLocationTrail::getRecordedAt, cutoff));
            return Math.max(deleted, 0);
        } catch (Exception e) {
            log.warn("清理过期位置足迹失败: {}", e.toString());
            return 0;
        }
    }

    private void cleanExpiredQuietly() {
        try {
            cleanExpired();
        } catch (Exception ignored) {
            // 查询时清理失败不影响列表
        }
    }

    private Map<String, Object> toView(FamilyMemberLocationTrail row, Long viewerUserId) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (row == null) return m;
        m.put("id", row.getId());
        m.put("userId", row.getUserId());
        String nick = StringUtils.hasText(row.getNickname()) ? row.getNickname() : "家人";
        m.put("nickname", nick);
        String role = row.getRole();
        m.put("role", role);
        boolean chef = role != null && ("CHEF".equalsIgnoreCase(role) || "ADMIN".equalsIgnoreCase(role));
        m.put("roleLabel", chef ? "做餐方" : "点单方");
        m.put("self", Objects.equals(row.getUserId(), viewerUserId));
        m.put("lat", row.getLat());
        m.put("lng", row.getLng());
        m.put("latText", FamilyMemberLocationService.formatCoord(row.getLat()));
        m.put("lngText", FamilyMemberLocationService.formatCoord(row.getLng()));
        m.put("accuracy", row.getAccuracy());
        m.put("accuracyText", FamilyMemberLocationService.formatAccuracy(row.getAccuracy()));
        m.put("placeName", row.getPlaceName());
        m.put("street", row.getStreet());
        m.put("address", row.getAddress());
        String addressText = firstText(row.getPlaceName(), row.getStreet(), row.getAddress());
        m.put("addressText", addressText);
        m.put("mapUrl", FamilyMemberLocationService.buildAmapWebUrl(row.getLat(), row.getLng(), addressText));
        LocalDateTime t = row.getRecordedAt();
        m.put("recordedAt", t);
        m.put("recordedAtText", t != null ? t.format(DATETIME_FMT) : null);
        m.put("timeText", t != null ? t.format(TIME_FMT) : null);
        return m;
    }

    private static String firstText(String a, String b, String c) {
        if (StringUtils.hasText(a)) return a;
        if (StringUtils.hasText(b)) return b;
        if (StringUtils.hasText(c)) return c;
        return null;
    }
}
