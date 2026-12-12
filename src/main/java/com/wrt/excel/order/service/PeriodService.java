package com.wrt.excel.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wrt.excel.order.entity.Dish;
import com.wrt.excel.order.entity.PeriodDay;
import com.wrt.excel.order.entity.PeriodSettings;
import com.wrt.excel.order.entity.User;
import com.wrt.excel.order.mapper.DishMapper;
import com.wrt.excel.order.mapper.PeriodDayMapper;
import com.wrt.excel.order.mapper.PeriodSettingsMapper;
import com.wrt.excel.order.mapper.UserMapper;
import com.wrt.excel.order.util.LoveZone;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 生理期小本：家庭一本，双方可改任意一天。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PeriodService {

    public static final List<String> SYMPTOM_LIBRARY = List.of(
            "腰酸", "腹痛", "头痛", "乏力", "情绪波动", "失眠", "腹胀", "想吃酸", "怕冷", "乳房胀痛"
    );

    private final PeriodSettingsMapper settingsMapper;
    private final PeriodDayMapper dayMapper;
    private final UserMapper userMapper;
    private final DishMapper dishMapper;
    private final WechatMpService wechatMpService;

    public Map<String, Object> overview(Long familyId, Long viewerId, String yearMonth) {
        PeriodSettings settings = ensureSettings(familyId, viewerId);
        YearMonth ym = parseYm(yearMonth);
        LocalDate start = ym.atDay(1);
        LocalDate end = ym.atEndOfMonth();
        LocalDate today = LoveZone.today();

        List<PeriodDay> monthDays = dayMapper.selectList(new LambdaQueryWrapper<PeriodDay>()
                .eq(PeriodDay::getFamilyId, familyId)
                .ge(PeriodDay::getDayDate, start)
                .le(PeriodDay::getDayDate, end)
                .orderByAsc(PeriodDay::getDayDate));

        List<PeriodDay> allRecent = dayMapper.selectList(new LambdaQueryWrapper<PeriodDay>()
                .eq(PeriodDay::getFamilyId, familyId)
                .eq(PeriodDay::getInPeriod, 1)
                .orderByDesc(PeriodDay::getDayDate)
                .last("LIMIT 400"));

        List<CycleView> cycles = buildCycles(allRecent);
        StatusView status = buildStatus(today, allRecent, settings, cycles);
        maybeRemind(familyId, settings, status);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("date", today.toString());
        data.put("yearMonth", ym.toString());
        data.put("noticeAcked", settings.getNoticeAckedAt() != null);
        data.put("settings", settingsView(settings));
        data.put("status", status.toMap());
        data.put("stats", statsView(cycles, settings));
        data.put("symptomLibrary", SYMPTOM_LIBRARY);
        data.put("flowOptions", List.of(
                Map.of("value", "LIGHT", "label", "轻"),
                Map.of("value", "MID", "label", "中"),
                Map.of("value", "HEAVY", "label", "重")
        ));
        data.put("days", monthDays.stream().map(d -> dayView(d, nickMap(familyId))).collect(Collectors.toList()));
        data.put("cycles", cycles.stream().limit(8).map(CycleView::toMap).collect(Collectors.toList()));
        data.put("nicknames", nickMap(familyId));
        data.put("disclaimer", "仅供两人日常互助，不构成医疗建议。");
        return data;
    }

    @Transactional
    public Map<String, Object> saveDay(Long familyId, Long userId, Map<String, Object> body) {
        LocalDate date = parseDate(body.get("date"));
        if (date == null) {
            date = LoveZone.today();
        }
        String action = body.get("action") == null ? "mark" : String.valueOf(body.get("action")).trim().toLowerCase(Locale.ROOT);

        if ("clear".equals(action) || "delete".equals(action)) {
            dayMapper.delete(new LambdaQueryWrapper<PeriodDay>()
                    .eq(PeriodDay::getFamilyId, familyId)
                    .eq(PeriodDay::getDayDate, date));
            return Map.of("deleted", true, "date", date.toString());
        }

        if ("start".equals(action)) {
            // 标记当天开始：当天 in_period；不自动填满后续
            upsertDay(familyId, userId, date, true, body);
        } else if ("end".equals(action)) {
            upsertDay(familyId, userId, date, true, body);
            // 结束日之后若误标了，不自动清；仅保证本日为经期最后一天的语义由日历着色体现
        } else {
            // mark / in
            boolean inPeriod = body.get("inPeriod") == null || truthy(body.get("inPeriod"));
            upsertDay(familyId, userId, date, inPeriod, body);
        }

        PeriodDay saved = dayMapper.selectOne(new LambdaQueryWrapper<PeriodDay>()
                .eq(PeriodDay::getFamilyId, familyId)
                .eq(PeriodDay::getDayDate, date)
                .last("LIMIT 1"));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("day", dayView(saved, nickMap(familyId)));
        out.put("message", "已记好～");
        return out;
    }

    @Transactional
    public Map<String, Object> ackNotice(Long familyId, Long userId) {
        PeriodSettings s = ensureSettings(familyId, userId);
        if (s.getNoticeAckedAt() == null) {
            s.setNoticeAckedAt(LoveZone.now());
            s.setNoticeAckedBy(userId);
            s.setUpdatedBy(userId);
            s.setUpdatedAt(LoveZone.now());
            settingsMapper.updateById(s);
        }
        return Map.of("noticeAcked", true);
    }

    @Transactional
    public Map<String, Object> updateSettings(Long familyId, Long userId, Map<String, Object> body) {
        PeriodSettings s = ensureSettings(familyId, userId);
        if (body.get("cycleLength") != null) {
            int v = intVal(body.get("cycleLength"), s.getCycleLength());
            s.setCycleLength(Math.min(45, Math.max(18, v)));
        }
        if (body.get("periodLength") != null) {
            int v = intVal(body.get("periodLength"), s.getPeriodLength());
            s.setPeriodLength(Math.min(10, Math.max(2, v)));
        }
        if (body.get("remindEnabled") != null) {
            s.setRemindEnabled(truthy(body.get("remindEnabled")) ? 1 : 0);
        }
        if (body.get("remindDaysBefore") != null) {
            int v = intVal(body.get("remindDaysBefore"), s.getRemindDaysBefore());
            s.setRemindDaysBefore(Math.min(7, Math.max(1, v)));
        }
        s.setUpdatedBy(userId);
        s.setUpdatedAt(LoveZone.now());
        settingsMapper.updateById(s);
        return settingsView(s);
    }

    /** 点单页弱提示：经期中则返回友好文案 + 清淡向菜 id */
    public Map<String, Object> friendlyTip(Long familyId) {
        LocalDate today = LoveZone.today();
        PeriodSettings settings = ensureSettings(familyId, null);
        List<PeriodDay> recent = dayMapper.selectList(new LambdaQueryWrapper<PeriodDay>()
                .eq(PeriodDay::getFamilyId, familyId)
                .eq(PeriodDay::getInPeriod, 1)
                .orderByDesc(PeriodDay::getDayDate)
                .last("LIMIT 120"));
        List<CycleView> cycles = buildCycles(recent);
        StatusView status = buildStatus(today, recent, settings, cycles);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("active", status.inPeriod);
        if (!status.inPeriod) {
            data.put("message", null);
            data.put("dishIds", List.of());
            return data;
        }
        data.put("message", "经期中 · 布布建议偏清淡暖胃，少折腾");
        data.put("dayIndex", status.dayIndex);
        List<Long> ids = pickFriendlyDishIds();
        data.put("dishIds", ids);
        return data;
    }

    private List<Long> pickFriendlyDishIds() {
        List<Dish> all = dishMapper.selectList(new LambdaQueryWrapper<Dish>().eq(Dish::getIsSoldOut, 0));
        if (all == null || all.isEmpty()) return List.of();
        String[] keys = {"清淡", "粥", "汤", "暖", "羹", "面"};
        List<Long> hit = new ArrayList<>();
        for (Dish d : all) {
            String blob = ((d.getName() == null ? "" : d.getName()) + " "
                    + (d.getDescription() == null ? "" : d.getDescription()) + " "
                    + (d.getTags() == null ? "" : d.getTags()));
            for (String k : keys) {
                if (blob.contains(k)) {
                    hit.add(d.getId());
                    break;
                }
            }
            if (hit.size() >= 12) break;
        }
        if (hit.isEmpty()) {
            // 兜底：推荐菜或前几道
            for (Dish d : all) {
                if (d.getIsRecommended() != null && d.getIsRecommended() == 1) {
                    hit.add(d.getId());
                }
                if (hit.size() >= 8) break;
            }
        }
        return hit;
    }

    private void upsertDay(Long familyId, Long userId, LocalDate date, boolean inPeriod, Map<String, Object> body) {
        PeriodDay existing = dayMapper.selectOne(new LambdaQueryWrapper<PeriodDay>()
                .eq(PeriodDay::getFamilyId, familyId)
                .eq(PeriodDay::getDayDate, date)
                .last("LIMIT 1"));
        LocalDateTime now = LoveZone.now();
        String flow = body.get("flow") == null ? null : String.valueOf(body.get("flow")).trim().toUpperCase(Locale.ROOT);
        if (flow != null && !Set.of("LIGHT", "MID", "HEAVY", "").contains(flow)) {
            flow = null;
        }
        if ("".equals(flow)) flow = null;
        Integer pain = null;
        if (body.get("pain") != null && StringUtils.hasText(String.valueOf(body.get("pain")))) {
            pain = Math.min(3, Math.max(0, intVal(body.get("pain"), 0)));
        }
        String symptoms = normalizeSymptoms(body.get("symptoms"));
        String note = body.get("note") == null ? null : String.valueOf(body.get("note")).trim();
        if (note != null && note.length() > 200) note = note.substring(0, 200);

        if (!inPeriod) {
            if (existing != null) {
                dayMapper.deleteById(existing.getId());
            }
            return;
        }

        if (existing == null) {
            PeriodDay row = new PeriodDay();
            row.setFamilyId(familyId);
            row.setDayDate(date);
            row.setInPeriod(1);
            row.setFlow(flow);
            row.setPain(pain);
            row.setSymptoms(symptoms);
            row.setNote(note);
            row.setRecordedBy(userId);
            row.setUpdatedBy(userId);
            row.setCreatedAt(now);
            row.setUpdatedAt(now);
            try {
                dayMapper.insert(row);
            } catch (DuplicateKeyException e) {
                existing = dayMapper.selectOne(new LambdaQueryWrapper<PeriodDay>()
                        .eq(PeriodDay::getFamilyId, familyId)
                        .eq(PeriodDay::getDayDate, date)
                        .last("LIMIT 1"));
                if (existing != null) {
                    patchExisting(existing, userId, flow, pain, symptoms, note, now, body);
                }
            }
        } else {
            patchExisting(existing, userId, flow, pain, symptoms, note, now, body);
        }
    }

    private void patchExisting(PeriodDay existing, Long userId, String flow, Integer pain,
                               String symptoms, String note, LocalDateTime now, Map<String, Object> body) {
        existing.setInPeriod(1);
        if (body.containsKey("flow")) existing.setFlow(flow);
        if (body.containsKey("pain")) existing.setPain(pain);
        if (body.containsKey("symptoms")) existing.setSymptoms(symptoms);
        if (body.containsKey("note")) existing.setNote(note);
        existing.setUpdatedBy(userId);
        existing.setUpdatedAt(now);
        dayMapper.updateById(existing);
    }

    private String normalizeSymptoms(Object raw) {
        if (raw == null) return null;
        TreeSet<String> set = new TreeSet<>();
        if (raw instanceof List<?> list) {
            for (Object o : list) {
                if (o == null) continue;
                String s = String.valueOf(o).trim();
                if (SYMPTOM_LIBRARY.contains(s)) set.add(s);
            }
        } else {
            for (String p : String.valueOf(raw).split("[,，]")) {
                String s = p.trim();
                if (SYMPTOM_LIBRARY.contains(s)) set.add(s);
            }
        }
        return set.isEmpty() ? null : String.join(",", set);
    }

    private PeriodSettings ensureSettings(Long familyId, Long userId) {
        PeriodSettings s = settingsMapper.selectOne(new LambdaQueryWrapper<PeriodSettings>()
                .eq(PeriodSettings::getFamilyId, familyId)
                .last("LIMIT 1"));
        if (s != null) return s;
        LocalDateTime now = LoveZone.now();
        s = new PeriodSettings();
        s.setFamilyId(familyId);
        s.setCycleLength(28);
        s.setPeriodLength(5);
        s.setRemindEnabled(0);
        s.setRemindDaysBefore(3);
        s.setUpdatedBy(userId);
        s.setCreatedAt(now);
        s.setUpdatedAt(now);
        try {
            settingsMapper.insert(s);
        } catch (DuplicateKeyException e) {
            return settingsMapper.selectOne(new LambdaQueryWrapper<PeriodSettings>()
                    .eq(PeriodSettings::getFamilyId, familyId)
                    .last("LIMIT 1"));
        }
        return s;
    }

    private void maybeRemind(Long familyId, PeriodSettings settings, StatusView status) {
        if (settings.getRemindEnabled() == null || settings.getRemindEnabled() != 1) return;
        if (status.predictedStart == null || status.daysUntilPredicted == null) return;
        int before = settings.getRemindDaysBefore() == null ? 3 : settings.getRemindDaysBefore();
        if (status.daysUntilPredicted < 0 || status.daysUntilPredicted > before) return;
        if (settings.getLastRemindPredDate() != null
                && settings.getLastRemindPredDate().equals(status.predictedStart)) {
            return;
        }
        try {
            String daysText = status.daysUntilPredicted == 0
                    ? "预计今天可能开始"
                    : ("预计还有 " + status.daysUntilPredicted + " 天");
            wechatMpService.notifyPeriodReminder(status.predictedStart.toString(), daysText);
            settings.setLastRemindPredDate(status.predictedStart);
            settings.setUpdatedAt(LoveZone.now());
            settingsMapper.updateById(settings);
        } catch (Exception e) {
            log.warn("经期提醒失败（忽略）: {}", e.getMessage());
        }
    }

    private List<CycleView> buildCycles(List<PeriodDay> recentDesc) {
        TreeSet<LocalDate> dates = new TreeSet<>();
        if (recentDesc != null) {
            for (PeriodDay d : recentDesc) {
                if (d.getDayDate() != null && d.getInPeriod() != null && d.getInPeriod() == 1) {
                    dates.add(d.getDayDate());
                }
            }
        }
        List<CycleView> cycles = new ArrayList<>();
        if (dates.isEmpty()) return cycles;
        LocalDate runStart = null;
        LocalDate prev = null;
        for (LocalDate d : dates) {
            if (runStart == null) {
                runStart = d;
                prev = d;
                continue;
            }
            if (ChronoUnit.DAYS.between(prev, d) == 1) {
                prev = d;
            } else {
                cycles.add(new CycleView(runStart, prev));
                runStart = d;
                prev = d;
            }
        }
        if (runStart != null) {
            cycles.add(new CycleView(runStart, prev));
        }
        cycles.sort(Comparator.comparing((CycleView c) -> c.start).reversed());
        return cycles;
    }

    private StatusView buildStatus(LocalDate today, List<PeriodDay> recentDesc,
                                   PeriodSettings settings, List<CycleView> cycles) {
        StatusView s = new StatusView();
        PeriodDay todayRow = null;
        if (recentDesc != null) {
            for (PeriodDay d : recentDesc) {
                if (today.equals(d.getDayDate()) && d.getInPeriod() != null && d.getInPeriod() == 1) {
                    todayRow = d;
                    break;
                }
            }
        }
        // also check if today in continuous block even if not in recentDesc slice oddly
        if (todayRow == null) {
            todayRow = dayMapper.selectOne(new LambdaQueryWrapper<PeriodDay>()
                    .eq(PeriodDay::getFamilyId, settings.getFamilyId())
                    .eq(PeriodDay::getDayDate, today)
                    .eq(PeriodDay::getInPeriod, 1)
                    .last("LIMIT 1"));
        }

        CycleView current = null;
        for (CycleView c : cycles) {
            if (!today.isBefore(c.start) && !today.isAfter(c.end)) {
                current = c;
                break;
            }
        }
        if (todayRow != null || current != null) {
            s.inPeriod = true;
            LocalDate start = current != null ? current.start : today;
            s.dayIndex = (int) ChronoUnit.DAYS.between(start, today) + 1;
            s.label = "经期中 · 第 " + s.dayIndex + " 天";
            s.currentStart = start;
            s.currentEnd = current != null ? current.end : today;
        } else {
            s.inPeriod = false;
            s.label = "间歇期";
        }

        CycleView last = cycles.isEmpty() ? null : cycles.get(0);
        if (last != null) {
            int cycleLen = settings.getCycleLength() == null ? 28 : settings.getCycleLength();
            s.predictedStart = last.start.plusDays(cycleLen);
            s.daysUntilPredicted = (int) ChronoUnit.DAYS.between(today, s.predictedStart);
            if (!s.inPeriod) {
                if (s.daysUntilPredicted >= 0) {
                    s.label = "间歇期 · 距预计还有 " + s.daysUntilPredicted + " 天";
                } else {
                    s.label = "间歇期 · 预计已过 " + (-s.daysUntilPredicted) + " 天（可更新记录）";
                }
            }
        } else if (!s.inPeriod) {
            s.label = "还没记过，点一下开始就好";
        }
        return s;
    }

    private Map<String, Object> statsView(List<CycleView> cycles, PeriodSettings settings) {
        Map<String, Object> m = new LinkedHashMap<>();
        List<CycleView> closed = cycles.stream()
                .filter(c -> ChronoUnit.DAYS.between(c.start, c.end) >= 0)
                .limit(6)
                .collect(Collectors.toList());
        double avgPeriod = closed.stream()
                .mapToInt(c -> (int) ChronoUnit.DAYS.between(c.start, c.end) + 1)
                .average()
                .orElse(settings.getPeriodLength() == null ? 5 : settings.getPeriodLength());
        Double avgCycle = null;
        if (closed.size() >= 2) {
            List<Integer> gaps = new ArrayList<>();
            for (int i = 0; i < closed.size() - 1; i++) {
                gaps.add((int) ChronoUnit.DAYS.between(closed.get(i + 1).start, closed.get(i).start));
            }
            avgCycle = gaps.stream().mapToInt(Integer::intValue).average().orElse(Double.NaN);
            if (avgCycle.isNaN()) avgCycle = null;
        }
        m.put("avgPeriodDays", Math.round(avgPeriod * 10) / 10.0);
        m.put("avgCycleDays", avgCycle == null ? null : Math.round(avgCycle * 10) / 10.0);
        m.put("sampleCycles", closed.size());
        m.put("configuredCycleLength", settings.getCycleLength());
        return m;
    }

    private Map<String, Object> settingsView(PeriodSettings s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("cycleLength", s.getCycleLength());
        m.put("periodLength", s.getPeriodLength());
        m.put("remindEnabled", s.getRemindEnabled() != null && s.getRemindEnabled() == 1);
        m.put("remindDaysBefore", s.getRemindDaysBefore());
        m.put("noticeAcked", s.getNoticeAckedAt() != null);
        return m;
    }

    private Map<String, Object> dayView(PeriodDay d, Map<Long, String> nicks) {
        if (d == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.getId());
        m.put("date", d.getDayDate() != null ? d.getDayDate().toString() : null);
        m.put("inPeriod", d.getInPeriod() != null && d.getInPeriod() == 1);
        m.put("flow", d.getFlow());
        m.put("pain", d.getPain());
        m.put("symptoms", d.getSymptoms() == null || d.getSymptoms().isBlank()
                ? List.of()
                : List.of(d.getSymptoms().split(",")));
        m.put("note", d.getNote());
        m.put("recordedBy", d.getRecordedBy());
        m.put("updatedBy", d.getUpdatedBy());
        m.put("recordedByName", nicks.getOrDefault(d.getRecordedBy(), "家人"));
        m.put("updatedByName", nicks.getOrDefault(d.getUpdatedBy(), "家人"));
        return m;
    }

    private Map<Long, String> nickMap(Long familyId) {
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>().eq(User::getFamilyId, familyId));
        Map<Long, String> m = new LinkedHashMap<>();
        if (users != null) {
            for (User u : users) {
                if (u != null && u.getId() != null) {
                    m.put(u.getId(), StringUtils.hasText(u.getNickname()) ? u.getNickname() : ("用户" + u.getId()));
                }
            }
        }
        return m;
    }

    private YearMonth parseYm(String yearMonth) {
        try {
            if (StringUtils.hasText(yearMonth)) return YearMonth.parse(yearMonth.trim());
        } catch (Exception ignored) {}
        return YearMonth.from(LoveZone.today());
    }

    private LocalDate parseDate(Object raw) {
        if (raw == null) return null;
        try {
            return LocalDate.parse(String.valueOf(raw).trim());
        } catch (Exception e) {
            throw new IllegalArgumentException("日期格式不对");
        }
    }

    private static boolean truthy(Object o) {
        if (o == null) return false;
        if (o instanceof Boolean b) return b;
        String s = String.valueOf(o).trim();
        return "1".equals(s) || "true".equalsIgnoreCase(s) || "yes".equalsIgnoreCase(s);
    }

    private static int intVal(Object o, int def) {
        try {
            return Integer.parseInt(String.valueOf(o).trim());
        } catch (Exception e) {
            return def;
        }
    }

    private static final class CycleView {
        final LocalDate start;
        final LocalDate end;

        CycleView(LocalDate start, LocalDate end) {
            this.start = start;
            this.end = end;
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("start", start.toString());
            m.put("end", end.toString());
            m.put("days", (int) ChronoUnit.DAYS.between(start, end) + 1);
            return m;
        }
    }

    private static final class StatusView {
        boolean inPeriod;
        Integer dayIndex;
        String label;
        LocalDate currentStart;
        LocalDate currentEnd;
        LocalDate predictedStart;
        Integer daysUntilPredicted;

        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("inPeriod", inPeriod);
            m.put("dayIndex", dayIndex);
            m.put("label", label);
            m.put("currentStart", currentStart != null ? currentStart.toString() : null);
            m.put("currentEnd", currentEnd != null ? currentEnd.toString() : null);
            m.put("predictedStart", predictedStart != null ? predictedStart.toString() : null);
            m.put("daysUntilPredicted", daysUntilPredicted);
            return m;
        }
    }
}
