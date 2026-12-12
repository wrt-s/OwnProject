package com.wrt.excel.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.wrt.excel.order.config.DreamProperties;
import com.wrt.excel.order.entity.Dish;
import com.wrt.excel.order.entity.DreamInterpret;
import com.wrt.excel.order.entity.FortuneDaily;
import com.wrt.excel.order.entity.User;
import com.wrt.excel.order.mapper.DishMapper;
import com.wrt.excel.order.mapper.DreamInterpretMapper;
import com.wrt.excel.order.mapper.FortuneDailyMapper;
import com.wrt.excel.order.mapper.UserMapper;
import com.wrt.excel.order.util.LoveZone;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 布布解梦：规则引擎默认；可选 DeepSeek；分享 / 日历 / 标签 / 运势彩蛋。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DreamService {

    public static final int MAX_TEXT = 800;

    private final DreamInterpretMapper dreamInterpretMapper;
    private final FortuneDailyMapper fortuneDailyMapper;
    private final DishMapper dishMapper;
    private final UserMapper userMapper;
    private final DislikeService dislikeService;
    private final AuthService authService;
    private final DeepSeekService deepSeekService;
    private final WechatMpService wechatMpService;
    private final AchievementService achievementService;
    private final DreamProperties dreamProperties;
    private final CoinService coinService;

    private static final List<String> PRESET_TAGS = List.of(
            "飞", "吃", "追", "考试", "见到对方", "迷路", "下雨", "回家"
    );

    private static final Map<String, String> MOOD_LABEL = Map.of(
            "SWEET", "甜梦",
            "BUSTLE", "闹腾",
            "FOOD", "想吃",
            "CALM", "安心",
            "MISS", "思念",
            "OTHER", "奇妙"
    );

    public Map<String, Object> today(Long userId) {
        LocalDate date = LoveZone.today();
        int used = countToday(userId, date);
        int limit = Math.max(1, dreamProperties.getDailyLimit());
        int remaining = Math.max(0, limit - used);
        int paidCost = Math.max(1, dreamProperties.getPaidCost());
        int balance = safeBalance(userId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("date", date.toString());
        data.put("used", used);
        data.put("limit", limit);
        data.put("remaining", remaining);
        data.put("aiEnabled", dreamProperties.isAiEnabled());
        data.put("free", remaining > 0);
        data.put("paidCost", paidCost);
        data.put("coinBalance", balance);
        data.put("canPay", remaining <= 0 && balance >= paidCost);
        data.put("presetTags", PRESET_TAGS);
        DreamInterpret latest = dreamInterpretMapper.selectOne(new LambdaQueryWrapper<DreamInterpret>()
                .eq(DreamInterpret::getUserId, userId)
                .orderByDesc(DreamInterpret::getCreatedAt)
                .last("LIMIT 1"));
        data.put("latest", latest == null ? null : toView(latest, userId, true));
        if (remaining > 0) {
            data.put("message", "昨晚梦到啥啦？布布竖起耳朵听～");
        } else if (balance >= paidCost) {
            data.put("message", "今天免费次数用完啦，花 " + paidCost + " 爱心币还能再解（余额 " + balance + "）");
        } else {
            data.put("message", "今天免费次数用完啦，再解需要 " + paidCost + " 爱心币（余额 " + balance + "）");
        }
        return data;
    }

    /**
     * @param payExtra 免费次数用尽时须为 true，才会扣爱心币；扣费仅在解梦落库成功后执行
     */
    @Transactional
    public Map<String, Object> interpret(Long userId, String text, List<String> tags, boolean payExtra) {
        String dreamText = text == null ? "" : text.trim();
        if (!StringUtils.hasText(dreamText) || dreamText.length() < 2) {
            throw new IllegalArgumentException("写短短几句梦境给布布听嘛～");
        }
        if (dreamText.length() > MAX_TEXT) {
            throw new IllegalArgumentException("梦有点太长啦，精简到 " + MAX_TEXT + " 字内好不好");
        }

        LocalDate date = LoveZone.today();
        int limit = Math.max(1, dreamProperties.getDailyLimit());
        int paidCost = Math.max(1, dreamProperties.getPaidCost());
        int used = countToday(userId, date);
        boolean needPay = used >= limit;
        if (needPay) {
            if (!payExtra) {
                throw new IllegalArgumentException("今天免费次数用完啦，花 " + paidCost + " 爱心币可以再解一梦");
            }
            int balance = safeBalance(userId);
            if (balance < paidCost) {
                throw new IllegalArgumentException("爱心币不够啦，再解一梦需要 " + paidCost
                        + " 币（当前 " + balance + "）");
            }
        }

        User user = userMapper.selectById(userId);
        String tagsCsv = normalizeTags(tags, dreamText);
        Map<String, String> parsed;
        String engine = "RULE";
        if (dreamProperties.isAiEnabled()) {
            try {
                Map<String, String> ai = deepSeekService.interpretDream(dreamText, tagsCsv);
                if (ai != null && StringUtils.hasText(ai.get("interpretText"))) {
                    parsed = ai;
                    engine = "AI";
                } else {
                    parsed = ruleInterpret(dreamText, tagsCsv);
                }
            } catch (Exception e) {
                log.warn("解梦 AI 失败，回落规则: {}", e.getMessage());
                parsed = ruleInterpret(dreamText, tagsCsv);
            }
        } else {
            parsed = ruleInterpret(dreamText, tagsCsv);
        }

        Dish dish = pickDish(userId);
        boolean fortuneEgg = hasFortuneToday(userId, date);
        String tip = parsed.getOrDefault("tipText", "梦只是梦，布布在这边陪你。");
        if (fortuneEgg) {
            tip = tip + " 今天运势也看过了，梦和运势叠在一起，布布觉得你今天特别完整～";
        }

        DreamInterpret row = new DreamInterpret();
        row.setUserId(userId);
        row.setFamilyId(user != null ? user.getFamilyId() : null);
        row.setDreamDate(date);
        row.setDreamText(dreamText);
        row.setTags(tagsCsv);
        row.setMood(parsed.getOrDefault("mood", "OTHER"));
        row.setMoodLabel(parsed.getOrDefault("moodLabel", MOOD_LABEL.getOrDefault(row.getMood(), "奇妙")));
        row.setInterpretText(parsed.get("interpretText"));
        row.setTipText(tip);
        if (dish != null) {
            row.setDishId(dish.getId());
            row.setDishName(dish.getName());
        }
        row.setEngine(engine);
        row.setFortuneEgg(fortuneEgg ? 1 : 0);
        row.setCreatedAt(LoveZone.now().withNano(0));
        dreamInterpretMapper.insert(row);

        if (needPay) {
            // 仅成功落库后扣币；同事务失败则整单回滚
            coinService.useCoins(userId, paidCost, "use_dream", "解梦加餐", row.getId());
        }

        List<?> unlocked = null;
        try {
            unlocked = achievementService.checkAndUnlockAchievements(userId);
        } catch (Exception e) {
            log.warn("解梦成就检查失败: {}", e.getMessage());
        }

        int usedAfter = used + 1;
        int remainingAfter = Math.max(0, limit - usedAfter);
        Map<String, Object> data = toView(row, userId, true);
        data.put("remaining", remainingAfter);
        data.put("used", usedAfter);
        data.put("limit", limit);
        data.put("paid", needPay);
        data.put("cost", needPay ? paidCost : 0);
        data.put("paidCost", paidCost);
        data.put("coinBalance", safeBalance(userId));
        data.put("free", remainingAfter > 0);
        data.put("unlockedAchievements", unlocked);
        return data;
    }

    private int safeBalance(Long userId) {
        try {
            Integer b = coinService.getBalance(userId);
            return b == null ? 0 : Math.max(0, b);
        } catch (Exception e) {
            log.warn("读取爱心币余额失败 userId={}: {}", userId, e.getMessage());
            return 0;
        }
    }

    public List<Map<String, Object>> history(Long userId, int limit) {
        int lim = limit <= 0 ? 20 : Math.min(limit, 50);
        List<DreamInterpret> list = dreamInterpretMapper.selectList(new LambdaQueryWrapper<DreamInterpret>()
                .eq(DreamInterpret::getUserId, userId)
                .orderByDesc(DreamInterpret::getCreatedAt)
                .last("LIMIT " + lim));
        List<Map<String, Object>> out = new ArrayList<>();
        for (DreamInterpret d : list) {
            out.add(toView(d, userId, false));
        }
        return out;
    }

    public Map<String, Object> calendar(Long userId, String yearMonth) {
        YearMonth ym;
        try {
            ym = (yearMonth == null || yearMonth.isBlank())
                    ? YearMonth.from(LoveZone.today())
                    : YearMonth.parse(yearMonth.trim());
        } catch (Exception e) {
            ym = YearMonth.from(LoveZone.today());
        }
        LocalDate start = ym.atDay(1);
        LocalDate end = ym.atEndOfMonth();
        List<DreamInterpret> list = dreamInterpretMapper.selectList(new LambdaQueryWrapper<DreamInterpret>()
                .eq(DreamInterpret::getUserId, userId)
                .ge(DreamInterpret::getDreamDate, start)
                .le(DreamInterpret::getDreamDate, end));
        Map<String, Integer> days = new TreeMap<>();
        if (list != null) {
            for (DreamInterpret d : list) {
                if (d.getDreamDate() == null) continue;
                String k = d.getDreamDate().toString();
                days.put(k, days.getOrDefault(k, 0) + 1);
            }
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("yearMonth", ym.toString());
        data.put("days", days);
        data.put("total", list == null ? 0 : list.size());
        return data;
    }

    public Map<String, Object> tagCloud(Long userId) {
        List<DreamInterpret> list = dreamInterpretMapper.selectList(new LambdaQueryWrapper<DreamInterpret>()
                .eq(DreamInterpret::getUserId, userId)
                .orderByDesc(DreamInterpret::getCreatedAt)
                .last("LIMIT 200"));
        Map<String, Integer> counts = new HashMap<>();
        if (list != null) {
            for (DreamInterpret d : list) {
                if (!StringUtils.hasText(d.getTags())) continue;
                for (String t : d.getTags().split("[,，]")) {
                    String tag = sanitizeTag(t);
                    if (tag == null) continue;
                    counts.merge(tag, 1, Integer::sum);
                }
            }
        }
        List<Map<String, Object>> cloud = counts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(24)
                .map(e -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("tag", e.getKey());
                    m.put("count", e.getValue());
                    return m;
                })
                .collect(Collectors.toList());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("tags", cloud);
        data.put("presetTags", PRESET_TAGS);
        return data;
    }

    /** 过滤空标签与历史乱码（如仅含 ? 的损坏 UTF-8 写入） */
    private static String sanitizeTag(String raw) {
        if (raw == null) return null;
        String tag = raw.trim();
        if (tag.isEmpty() || tag.length() > 12) return null;
        if (tag.chars().allMatch(ch -> ch == '?' || ch == '\uFFFD')) return null;
        return tag;
    }

    @Transactional
    public Map<String, Object> share(Long userId, Long dreamId) {
        DreamInterpret d = requireOwn(userId, dreamId);
        User partner = authService.findFamilyPartner(userId);
        if (partner == null || partner.getId() == null) {
            throw new IllegalArgumentException("还没有可发送的对方哦");
        }
        if (d.getSharedAt() != null && partner.getId().equals(d.getSharedToUserId())) {
            Map<String, Object> again = toView(d, userId, true);
            again.put("message", "这条已经发给对方啦");
            return again;
        }
        d.setSharedAt(LoveZone.now());
        d.setSharedToUserId(partner.getId());
        d.setPartnerSeenAt(null);
        dreamInterpretMapper.updateById(d);

        User me = userMapper.selectById(userId);
        String nick = me != null && StringUtils.hasText(me.getNickname()) ? me.getNickname() : "家人";
        boolean toChef = partner.isChef();
        try {
            wechatMpService.notifyDreamShare(nick, toChef, d.getId());
        } catch (Exception e) {
            log.warn("解梦微信提醒失败（忽略）: {}", e.getMessage());
        }

        Map<String, Object> data = toView(d, userId, true);
        data.put("message", "已发给对方，布布也提醒了一下～");
        return data;
    }

    public Map<String, Object> pendingInvite(Long userId) {
        DreamInterpret d = dreamInterpretMapper.selectOne(new LambdaQueryWrapper<DreamInterpret>()
                .eq(DreamInterpret::getSharedToUserId, userId)
                .isNotNull(DreamInterpret::getSharedAt)
                .isNull(DreamInterpret::getPartnerSeenAt)
                .orderByAsc(DreamInterpret::getSharedAt)
                .last("LIMIT 1"));
        Map<String, Object> data = new LinkedHashMap<>();
        if (d == null) {
            data.put("hasInvite", false);
            return data;
        }
        User from = userMapper.selectById(d.getUserId());
        String nick = from != null && StringUtils.hasText(from.getNickname()) ? from.getNickname() : "对方";
        data.put("hasInvite", true);
        data.put("type", "dream");
        data.put("id", d.getId());
        data.put("title", "对方发来一段梦话");
        data.put("message", nick + " 想把一段梦说给你听～");
        data.put("jumpPath", "/dream?shared=" + d.getId());
        data.put("fromNickname", nick);
        return data;
    }

    @Transactional
    public void ackInvite(Long userId, Long dreamId) {
        LambdaUpdateWrapper<DreamInterpret> w = new LambdaUpdateWrapper<DreamInterpret>()
                .eq(DreamInterpret::getSharedToUserId, userId)
                .isNotNull(DreamInterpret::getSharedAt)
                .isNull(DreamInterpret::getPartnerSeenAt)
                .set(DreamInterpret::getPartnerSeenAt, LoveZone.now());
        if (dreamId != null) {
            w.eq(DreamInterpret::getId, dreamId);
        }
        dreamInterpretMapper.update(null, w);
    }

    public Map<String, Object> sharedDetail(Long viewerId, Long dreamId) {
        DreamInterpret d = dreamInterpretMapper.selectById(dreamId);
        if (d == null) {
            throw new IllegalArgumentException("梦话不存在");
        }
        boolean owner = viewerId.equals(d.getUserId());
        boolean partner = d.getSharedToUserId() != null && viewerId.equals(d.getSharedToUserId())
                && d.getSharedAt() != null;
        if (!owner && !partner) {
            throw new IllegalArgumentException("这条梦话还没有分享给你");
        }
        if (partner && d.getPartnerSeenAt() == null) {
            d.setPartnerSeenAt(LoveZone.now());
            dreamInterpretMapper.updateById(d);
        }
        return toView(d, viewerId, true);
    }

    /** 成就：连续记梦天数（按 dream_date 去重，上海日） */
    public int consecutiveDreamDays(Long userId) {
        List<DreamInterpret> list = dreamInterpretMapper.selectList(new LambdaQueryWrapper<DreamInterpret>()
                .eq(DreamInterpret::getUserId, userId)
                .select(DreamInterpret::getDreamDate));
        if (list == null || list.isEmpty()) return 0;
        TreeSet<LocalDate> dates = new TreeSet<>();
        for (DreamInterpret d : list) {
            if (d.getDreamDate() != null) dates.add(d.getDreamDate());
        }
        if (dates.isEmpty()) return 0;
        LocalDate today = LoveZone.today();
        LocalDate last = dates.last();
        if (last.isBefore(today.minusDays(1))) {
            return 0;
        }
        int streak = 1;
        LocalDate cur = last;
        while (true) {
            cur = cur.minusDays(1);
            if (dates.contains(cur)) streak++;
            else break;
        }
        return streak;
    }

    private int countToday(Long userId, LocalDate date) {
        Long c = dreamInterpretMapper.selectCount(new LambdaQueryWrapper<DreamInterpret>()
                .eq(DreamInterpret::getUserId, userId)
                .eq(DreamInterpret::getDreamDate, date));
        return c == null ? 0 : c.intValue();
    }

    private boolean hasFortuneToday(Long userId, LocalDate date) {
        Long c = fortuneDailyMapper.selectCount(new LambdaQueryWrapper<FortuneDaily>()
                .eq(FortuneDaily::getUserId, userId)
                .eq(FortuneDaily::getFortuneDate, date));
        return c != null && c > 0;
    }

    private DreamInterpret requireOwn(Long userId, Long dreamId) {
        if (dreamId == null) throw new IllegalArgumentException("缺少梦话 id");
        DreamInterpret d = dreamInterpretMapper.selectById(dreamId);
        if (d == null || !userId.equals(d.getUserId())) {
            throw new IllegalArgumentException("只能分享自己的梦话");
        }
        return d;
    }

    private Map<String, Object> toView(DreamInterpret d, Long viewerId, boolean withDish) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.getId());
        m.put("dreamDate", d.getDreamDate() != null ? d.getDreamDate().toString() : null);
        m.put("dreamText", d.getDreamText());
        m.put("tags", d.getTags());
        m.put("mood", d.getMood());
        m.put("moodLabel", d.getMoodLabel());
        m.put("interpretText", d.getInterpretText());
        m.put("tipText", d.getTipText());
        m.put("engine", d.getEngine());
        m.put("fortuneEgg", d.getFortuneEgg() != null && d.getFortuneEgg() == 1);
        m.put("shared", d.getSharedAt() != null);
        m.put("sharedAt", d.getSharedAt());
        m.put("mine", viewerId != null && viewerId.equals(d.getUserId()));
        m.put("createdAt", d.getCreatedAt());
        if (withDish && d.getDishId() != null) {
            m.put("dish", dishBrief(d.getDishId(), d.getDishName()));
        } else if (d.getDishName() != null) {
            m.put("dishName", d.getDishName());
        }
        return m;
    }

    private Map<String, Object> dishBrief(Long dishId, String fallback) {
        Dish dish = dishMapper.selectById(dishId);
        Map<String, Object> m = new LinkedHashMap<>();
        if (dish == null) {
            m.put("id", dishId);
            m.put("name", fallback);
            m.put("badge", "梦里惦记");
            return m;
        }
        m.put("id", dish.getId());
        m.put("name", dish.getName());
        m.put("description", dish.getDescription());
        m.put("imageUrl", dish.getImageUrl());
        m.put("price", dish.getPrice());
        m.put("priceType", dish.getPriceType() != null ? dish.getPriceType() : "爱心币");
        m.put("soldOut", dish.getIsSoldOut() != null && dish.getIsSoldOut() == 1);
        m.put("badge", "梦里惦记");
        return m;
    }

    private Dish pickDish(Long userId) {
        try {
            List<Long> dislike = dislikeService.getUserDislikeDishIds(userId);
            List<Dish> all = dishMapper.selectList(new LambdaQueryWrapper<Dish>().eq(Dish::getIsSoldOut, 0));
            if (all == null || all.isEmpty()) return null;
            List<Dish> avail = all.stream()
                    .filter(d -> d != null && d.getId() != null)
                    .filter(d -> dislike == null || !dislike.contains(d.getId()))
                    .collect(Collectors.toCollection(ArrayList::new));
            if (avail.isEmpty()) return null;
            return avail.get(new Random().nextInt(avail.size()));
        } catch (Exception e) {
            log.warn("解梦选菜失败（忽略） userId={}: {}", userId, e.getMessage());
            return null;
        }
    }

    private String normalizeTags(List<String> tags, String text) {
        TreeSet<String> set = new TreeSet<>();
        if (tags != null) {
            for (String t : tags) {
                String s = sanitizeTag(t);
                if (s != null) set.add(s);
            }
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (String p : PRESET_TAGS) {
            if (text.contains(p) || lower.contains(p.toLowerCase(Locale.ROOT))) {
                set.add(p);
            }
        }
        if (set.isEmpty()) return null;
        return String.join(",", set);
    }

    Map<String, String> ruleInterpret(String text, String tagsCsv) {
        String blob = (text + " " + (tagsCsv == null ? "" : tagsCsv));
        String mood = "OTHER";
        if (containsAny(blob, "吃", "蛋糕", "火锅", "面", "饿", "零食", "奥利奥")) mood = "FOOD";
        else if (containsAny(blob, "对方", "宝宝", "抱抱", "亲亲", "想你", "见到对方", "婚礼")) mood = "MISS";
        else if (containsAny(blob, "追", "跑", "赶", "考试", "迟到", "丢", "迷路", "吵")) mood = "BUSTLE";
        else if (containsAny(blob, "飞", "云", "星", "月", "彩虹", "甜", "笑", "抱抱")) mood = "SWEET";
        else if (containsAny(blob, "家", "床", "安静", "雨", "睡", "回家")) mood = "CALM";

        List<String> interprets = switch (mood) {
            case "FOOD" -> List.of(
                    "梦里都在惦记吃的？布布懂，胃和心有时候一起说话。",
                    "这个梦香香的，像在提醒你今晚点点喜欢的。"
            );
            case "MISS" -> List.of(
                    "梦里有惦记的人呢。布布觉得，想见就见，醒着也能贴贴。",
                    "思念钻进梦里了～说明心里有很软的一块。"
            );
            case "BUSTLE" -> List.of(
                    "梦里有点忙忙碌碌，醒了记得喝口水缓缓。",
                    "追赶也好、考试也好，都只是梦的小剧场，布布给你拍拍。"
            );
            case "SWEET" -> List.of(
                    "这个梦甜甜的，像被好好抱了一下。",
                    "飞起来或亮起来的梦，布布先替你开心一下。"
            );
            case "CALM" -> List.of(
                    "安安静静的梦，说明身体在帮你回血。",
                    "回家、下雨、软软的床……布布也想待在这种梦里。"
            );
            default -> List.of(
                    "梦有点奇妙，布布听完先给你竖个大拇指。",
                    "记下来就很好啦，梦不必事事有答案。"
            );
        };
        List<String> tips = switch (mood) {
            case "FOOD" -> List.of("今晚点单页见～听胃的。", "想吃就点，布布支持。");
            case "MISS" -> List.of("醒着也跟对方说一句软话吧。", "发个表情包也算送达想念。");
            case "BUSTLE" -> List.of("今天节奏慢半拍也没关系。", "深呼吸三次，再打开点单页。");
            case "SWEET" -> List.of("把好心情带到早餐或宵夜里。", "可以给自己点个小奖励菜。");
            case "CALM" -> List.of("适合清淡一点的晚餐。", "早睡一丢丢，梦会更软。");
            default -> List.of("梦只是梦，布布在这边陪你。", "写下来就好，不必较真。");
        };
        Random rnd = new Random(text.hashCode() * 31L + System.nanoTime());
        Map<String, String> out = new LinkedHashMap<>();
        out.put("mood", mood);
        out.put("moodLabel", MOOD_LABEL.getOrDefault(mood, "奇妙"));
        out.put("interpretText", interprets.get(rnd.nextInt(interprets.size())));
        out.put("tipText", tips.get(rnd.nextInt(tips.size())));
        return out;
    }

    private static boolean containsAny(String blob, String... keys) {
        for (String k : keys) {
            if (blob.contains(k)) return true;
        }
        return false;
    }
}
