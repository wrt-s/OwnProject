package com.wrt.excel.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.wrt.excel.order.entity.Anniversary;
import com.wrt.excel.order.mapper.AnniversaryMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 纪念日服务
 */
@Slf4j
@Service
public class AnniversaryService {

    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    public static final LocalTime DEFAULT_REMINDER_TIME = LocalTime.of(9, 0);

    @Autowired
    private AnniversaryMapper anniversaryMapper;

    @Autowired
    private ServerChanService serverChanService;

    @Autowired
    private AppNotifyService appNotifyService;

    @Autowired
    private WechatMpService wechatMpService;

    public Anniversary getById(Long id) {
        return anniversaryMapper.selectById(id);
    }

    public void addAnniversary(Anniversary anniversary) {
        if (anniversary.getIsActive() == null) {
            anniversary.setIsActive(1);
        }
        normalizeReminderFields(anniversary, null);
        anniversary.setLastReminderSentAt(null);
        anniversaryMapper.insert(anniversary);
        log.info("添加纪念日: {}", anniversary.getName());
    }

    public void updateAnniversary(Anniversary anniversary) {
        Anniversary existing = anniversary.getId() != null ? anniversaryMapper.selectById(anniversary.getId()) : null;
        normalizeReminderFields(anniversary, existing);
        boolean settingsChanged = existing == null || !reminderSettingsUnchanged(existing, anniversary);
        // 不让客户端直接改去重字段
        anniversary.setLastReminderSentAt(null);
        anniversaryMapper.updateById(anniversary);
        if (settingsChanged) {
            anniversaryMapper.update(null, new LambdaUpdateWrapper<Anniversary>()
                    .eq(Anniversary::getId, anniversary.getId())
                    .set(Anniversary::getLastReminderSentAt, null));
        } else if (existing != null) {
            anniversaryMapper.update(null, new LambdaUpdateWrapper<Anniversary>()
                    .eq(Anniversary::getId, anniversary.getId())
                    .set(Anniversary::getLastReminderSentAt, existing.getLastReminderSentAt()));
        }
        log.info("更新纪念日: {}", anniversary.getId());
    }

    public void deleteAnniversary(Long id) {
        anniversaryMapper.deleteById(id);
        log.info("删除纪念日: {}", id);
    }

    public List<Anniversary> getUserAnniversaries(Long familyId) {
        LambdaQueryWrapper<Anniversary> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Anniversary::getFamilyId, familyId)
               .eq(Anniversary::getIsActive, 1)
               .orderByAsc(Anniversary::getDate);
        return anniversaryMapper.selectList(wrapper);
    }

    public List<Anniversary> getUpcomingAnniversaries(Long familyId, int days) {
        LocalDate today = LocalDate.now(ZONE);
        LocalDate endDate = today.plusDays(days);
        List<Anniversary> allAnniversaries = getUserAnniversaries(familyId);
        return allAnniversaries.stream()
                .filter(a -> {
                    LocalDate thisYearDate = a.getDate().withYear(today.getYear());
                    if (thisYearDate.isBefore(today)) {
                        thisYearDate = thisYearDate.plusYears(1);
                    }
                    return !thisYearDate.isAfter(endDate);
                })
                .sorted((a1, a2) -> {
                    LocalDate date1 = a1.getDate().withYear(today.getYear());
                    if (date1.isBefore(today)) {
                        date1 = date1.plusYears(1);
                    }
                    LocalDate date2 = a2.getDate().withYear(today.getYear());
                    if (date2.isBefore(today)) {
                        date2 = date2.plusYears(1);
                    }
                    return date1.compareTo(date2);
                })
                .collect(Collectors.toList());
    }

    public int getDaysUntilAnniversary(Anniversary anniversary) {
        LocalDate today = LocalDate.now(ZONE);
        LocalDate nextDate = anniversary.getDate().withYear(today.getYear());
        if (nextDate.isBefore(today)) {
            nextDate = nextDate.plusYears(1);
        }
        return (int) ChronoUnit.DAYS.between(today, nextDate);
    }

    /**
     * 每分钟由定时任务调用：到「提前 N 天」且到点则推送一次（同日去重）。
     */
    public int processDueReminders() {
        LocalDateTime now = LocalDateTime.now(ZONE);
        LocalDate today = now.toLocalDate();
        LocalTime clock = now.toLocalTime().withSecond(0).withNano(0);

        LambdaQueryWrapper<Anniversary> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Anniversary::getIsActive, 1)
               .and(w -> w.isNull(Anniversary::getReminderEnabled)
                       .or()
                       .ne(Anniversary::getReminderEnabled, 0));
        List<Anniversary> list = anniversaryMapper.selectList(wrapper);
        int sent = 0;
        for (Anniversary a : list) {
            try {
                if (a.getReminderDays() == null || a.getDate() == null) {
                    continue;
                }
                if (a.getReminderEnabled() != null && a.getReminderEnabled() == 0) {
                    continue;
                }
                LocalTime want = a.getReminderTime() != null ? a.getReminderTime() : DEFAULT_REMINDER_TIME;
                if (want.getHour() != clock.getHour() || want.getMinute() != clock.getMinute()) {
                    continue;
                }
                int daysUntil = getDaysUntilAnniversary(a);
                if (daysUntil != a.getReminderDays()) {
                    continue;
                }
                if (a.getLastReminderSentAt() != null
                        && a.getLastReminderSentAt().toLocalDate().equals(today)) {
                    continue;
                }
                if (fireReminder(a, daysUntil, now)) {
                    sent++;
                }
            } catch (Exception e) {
                log.error("纪念日提醒处理失败 id={}: {}", a.getId(), e.getMessage());
            }
        }
        if (sent > 0) {
            log.info("纪念日提醒本轮发送 {} 条", sent);
        }
        return sent;
    }

    /**
     * 手动触发一条提醒（测试用）；不要求刚好到期。
     */
    public boolean sendReminderNow(Long id) {
        Anniversary a = anniversaryMapper.selectById(id);
        if (a == null) {
            return false;
        }
        int daysUntil = getDaysUntilAnniversary(a);
        return fireReminder(a, daysUntil, LocalDateTime.now(ZONE));
    }

    private boolean fireReminder(Anniversary a, int daysUntil, LocalDateTime now) {
        String dateStr = a.getDate() != null ? a.getDate().toString() : "";
        String name = a.getName() != null ? a.getName() : "纪念日";
        boolean sc = serverChanService.sendAnniversaryReminder(name, dateStr, daysUntil, a.getType());
        try {
            wechatMpService.notifyAnniversary(name, dateStr, daysUntil, a.getType(), a.getDescription());
        } catch (Exception e) {
            log.warn("WeChat anniversary notify failed (ignored): {}", e.getMessage());
        }
        try {
            String title = daysUntil == 0
                    ? ("💕 今天是「" + name + "」")
                    : ("💕 「" + name + "」还有 " + daysUntil + " 天");
            String body = "日期 " + dateStr
                    + (a.getDescription() != null && !a.getDescription().isBlank()
                    ? (" · " + a.getDescription().trim()) : "");
            if (body.length() > 200) {
                body = body.substring(0, 199) + "…";
            }
            appNotifyService.notifyAnniversary(a.getFamilyId(), title, body, String.valueOf(a.getId()));
        } catch (Exception e) {
            log.warn("AppNotify anniversary failed (ignored): {}", e.getMessage());
        }
        anniversaryMapper.update(null, new LambdaUpdateWrapper<Anniversary>()
                .eq(Anniversary::getId, a.getId())
                .set(Anniversary::getLastReminderSentAt, now));
        log.info("纪念日提醒已发送 id={} name={} daysUntil={} serverChan={}", a.getId(), name, daysUntil, sc);
        return true;
    }

    private void normalizeReminderFields(Anniversary anniversary, Anniversary existing) {
        if (anniversary.getReminderEnabled() == null) {
            anniversary.setReminderEnabled(existing != null && existing.getReminderEnabled() != null
                    ? existing.getReminderEnabled() : 1);
        }
        if (anniversary.getReminderDays() == null) {
            anniversary.setReminderDays(existing != null && existing.getReminderDays() != null
                    ? existing.getReminderDays() : 3);
        }
        if (anniversary.getReminderDays() < 0) {
            anniversary.setReminderDays(0);
        }
        if (anniversary.getReminderDays() > 365) {
            anniversary.setReminderDays(365);
        }
        if (anniversary.getReminderTime() == null) {
            anniversary.setReminderTime(existing != null && existing.getReminderTime() != null
                    ? existing.getReminderTime() : DEFAULT_REMINDER_TIME);
        } else {
            anniversary.setReminderTime(anniversary.getReminderTime().withSecond(0).withNano(0));
        }
    }

    private boolean reminderSettingsUnchanged(Anniversary existing, Anniversary next) {
        return Objects.equals(existing.getReminderEnabled(), next.getReminderEnabled())
                && Objects.equals(existing.getReminderDays(), next.getReminderDays())
                && Objects.equals(
                    existing.getReminderTime() != null ? existing.getReminderTime().withSecond(0).withNano(0) : null,
                    next.getReminderTime() != null ? next.getReminderTime().withSecond(0).withNano(0) : null);
    }
}
