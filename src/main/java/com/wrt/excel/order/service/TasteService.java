package com.wrt.excel.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.wrt.excel.order.entity.Dish;
import com.wrt.excel.order.entity.TastePick;
import com.wrt.excel.order.entity.User;
import com.wrt.excel.order.mapper.DishMapper;
import com.wrt.excel.order.mapper.TastePickMapper;
import com.wrt.excel.order.mapper.UserMapper;
import com.wrt.excel.order.util.LoveZone;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 今日口味：双方各选偏甜/偏咸/清淡，都选完才揭晓；相同则点单页置顶对应口味菜。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TasteService {

    public static final String SWEET = "偏甜";
    public static final String SALTY = "偏咸";
    public static final String LIGHT = "清淡";

    private static final Set<String> ALLOWED = Set.of(SWEET, SALTY, LIGHT);

    private final TastePickMapper tastePickMapper;
    private final DishMapper dishMapper;
    private final UserMapper userMapper;
    private final AuthService authService;
    private final WechatMpService wechatMpService;

    private static final long REMIND_COOLDOWN_MS = 60_000L;
    private final ConcurrentHashMap<String, Long> lastRemindAt = new ConcurrentHashMap<>();

    public Map<String, Object> today(Long userId) {
        User me = requireUser(userId);
        User partner = authService.findFamilyPartner(userId);
        LocalDate date = LoveZone.today();
        Long familyId = familyIdOf(me);

        TastePick mine = findPick(familyId, date, userId);
        TastePick theirs = (partner == null) ? null : findPick(familyId, date, partner.getId());

        boolean iSubmitted = mine != null;
        boolean theySubmitted = theirs != null;
        boolean revealed = iSubmitted && theySubmitted;
        boolean matched = revealed && mine.getTaste().equals(theirs.getTaste());

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("date", date.toString());
        data.put("choices", List.of(SWEET, SALTY, LIGHT));
        data.put("partnerAvailable", partner != null);
        data.put("partner", brief(partner));
        data.put("myTaste", iSubmitted ? mine.getTaste() : null);
        data.put("mySubmitted", iSubmitted);
        data.put("partnerSubmitted", theySubmitted);
        data.put("revealed", revealed);
        data.put("partnerTaste", revealed ? theirs.getTaste() : null);
        data.put("matched", revealed ? matched : null);
        data.put("matchedTaste", matched ? mine.getTaste() : null);
        data.put("pinnedDishIds", matched ? pinnedDishIds(mine.getTaste()) : List.of());
        data.put("status", statusOf(iSubmitted, theySubmitted, partner));
        data.put("canRemind", iSubmitted && !theySubmitted && partner != null);
        data.put("message", messageOf(iSubmitted, theySubmitted, matched, partner, mine, theirs));
        return data;
    }

    /**
     * 点单页置顶用：仅当双方今天选了同一口味时返回。
     */
    public Map<String, Object> matchToday(Long userId) {
        Map<String, Object> today = today(userId);
        Map<String, Object> data = new LinkedHashMap<>();
        boolean matched = Boolean.TRUE.equals(today.get("matched"));
        data.put("matched", matched);
        data.put("date", today.get("date"));
        data.put("taste", matched ? today.get("matchedTaste") : null);
        data.put("pinnedDishIds", matched ? today.get("pinnedDishIds") : List.of());
        int pinCount = ((List<?>) data.get("pinnedDishIds")).size();
        if (matched) {
            String taste = String.valueOf(today.get("matchedTaste"));
            data.put("message", pinCount > 0
                    ? ("今日口味一致：" + taste + "，已置顶 " + pinCount + " 道对应菜")
                    : ("今日口味一致：" + taste + "，给菜品加上「" + taste + "」等标签后会自动置顶"));
        } else {
            data.put("message", "今天还没有一致的口味，点单页不置顶");
        }
        return data;
    }

    @Transactional
    public Map<String, Object> submit(Long userId, String rawTaste) {
        User me = requireUser(userId);
        User partner = authService.findFamilyPartner(userId);
        if (partner == null || partner.getId() == null) {
            throw new IllegalArgumentException("还没有可邀请的家人，等对方加入家庭后再选");
        }
        String taste = normalizeTaste(rawTaste);
        LocalDate date = LoveZone.today();
        LocalDateTime now = LoveZone.now();
        Long familyId = familyIdOf(me);

        TastePick existing = findPick(familyId, date, userId);
        if (existing == null) {
            TastePick pick = new TastePick();
            pick.setFamilyId(familyId);
            pick.setTasteDate(date);
            pick.setUserId(userId);
            pick.setTaste(taste);
            pick.setSubmittedAt(now);
            pick.setCreatedAt(now);
            try {
                tastePickMapper.insert(pick);
            } catch (DuplicateKeyException e) {
                log.info("今日口味重复提交已忽略 userId={} date={}", userId, date);
            }
        }

        TastePick theirs = findPick(familyId, date, partner.getId());
        if (theirs == null) {
            String nickname = displayName(me);
            boolean toChef = partner.isChef();
            runAfterCommit(() -> {
                try {
                    wechatMpService.notifyTasteInvite(nickname, toChef);
                } catch (Exception e) {
                    log.warn("今日口味微信邀请发送失败（已忽略）: {}", e.getMessage());
                }
            });
        }

        log.info("用户 {} 提交今日口味 {}，对方已选={}", userId, taste, theirs != null);
        return today(userId);
    }


    /**
     * 已选今日口味、对方还未选时，再次发送公众号邀请，并让对方打开 App 时重新弹出提醒。
     */
    @Transactional
    public Map<String, Object> remind(Long userId) {
        User me = requireUser(userId);
        User partner = authService.findFamilyPartner(userId);
        if (partner == null || partner.getId() == null) {
            throw new IllegalArgumentException("还没有可邀请的家人，等对方加入家庭后再提醒");
        }
        LocalDate date = LoveZone.today();
        Long familyId = familyIdOf(me);
        TastePick mine = findPick(familyId, date, userId);
        if (mine == null) {
            throw new IllegalArgumentException("先选好自己的口味，再提醒对方");
        }
        if (findPick(familyId, date, partner.getId()) != null) {
            throw new IllegalArgumentException(displayName(partner) + " 已经选过了");
        }
        String key = "taste:" + familyId + ":" + date;
        ensureRemindAllowed(key);
        // updateById 默认不写 null，必须显式清空，对方打开 App 才会再次弹出邀请。
        tastePickMapper.update(null, new LambdaUpdateWrapper<TastePick>()
                .eq(TastePick::getId, mine.getId())
                .setSql("invite_seen_at = NULL"));
        mine.setInviteSeenAt(null);
        String nickname = displayName(me);
        boolean toChef = partner.isChef();
        runAfterCommit(() -> {
            try {
                wechatMpService.notifyTasteInvite(nickname, toChef);
            } catch (Exception e) {
                log.warn("今日口味再次提醒发送失败（已忽略）: {}", e.getMessage());
            }
        });
        markReminded(key);
        log.info("用户 {} 再次提醒今日口味", userId);
        Map<String, Object> data = today(userId);
        data.put("message", "已再次提醒" + displayName(partner) + "，请TA查看微信公众号或打开 App");
        return data;
    }

    public Map<String, Object> pendingInvite(Long userId) {
        User me = requireUser(userId);
        User partner = authService.findFamilyPartner(userId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("hasInvite", false);
        if (partner == null) {
            return data;
        }
        LocalDate date = LoveZone.today();
        Long familyId = familyIdOf(me);
        if (findPick(familyId, date, userId) != null) {
            return data;
        }
        TastePick theirs = findPick(familyId, date, partner.getId());
        if (theirs == null || theirs.getInviteSeenAt() != null) {
            return data;
        }
        data.put("hasInvite", true);
        data.put("type", "taste");
        data.put("date", date.toString());
        data.put("partnerNickname", displayName(partner));
        data.put("title", "今日口味邀请");
        data.put("message", displayName(partner) + " 选了今日口味，也来选一个");
        data.put("jumpPath", "/taste");
        return data;
    }

    @Transactional
    public void ackInvite(Long userId) {
        User me = requireUser(userId);
        User partner = authService.findFamilyPartner(userId);
        if (partner == null) {
            return;
        }
        TastePick theirs = findPick(familyIdOf(me), LoveZone.today(), partner.getId());
        if (theirs == null || theirs.getInviteSeenAt() != null) {
            return;
        }
        theirs.setInviteSeenAt(LoveZone.now());
        tastePickMapper.updateById(theirs);
    }

    public List<Long> pinnedDishIds(String taste) {
        List<Long> ids = new ArrayList<>();
        List<Dish> dishes = dishMapper.selectList(new LambdaQueryWrapper<Dish>()
                .orderByAsc(Dish::getSortOrder)
                .orderByDesc(Dish::getId));
        if (dishes == null) {
            return ids;
        }
        for (Dish d : dishes) {
            if (matchesTaste(d, taste)) {
                ids.add(d.getId());
            }
        }
        return ids;
    }

    static boolean matchesTaste(Dish d, String taste) {
        if (d == null || taste == null) {
            return false;
        }
        List<String> keys = aliases(taste);
        if (keys.isEmpty()) {
            return false;
        }
        if (containsAnyToken(d.getTags(), keys, true)) {
            return true;
        }
        if (containsAnyToken(d.getName(), keys, false)) {
            return true;
        }
        return containsAnyToken(d.getDescription(), keys, false);
    }

    private static List<String> aliases(String taste) {
        if (SWEET.equals(taste)) {
            return List.of("偏甜", "甜味", "甜口", "甜品", "甜甜");
        }
        if (SALTY.equals(taste)) {
            return List.of("偏咸", "咸味", "咸口", "咸香");
        }
        if (LIGHT.equals(taste)) {
            return List.of("清淡", "清爽", "淡口", "少油", "少盐");
        }
        return List.of();
    }

    private static boolean containsAnyToken(String text, List<String> keys, boolean splitTags) {
        if (text == null || text.isBlank()) {
            return false;
        }
        if (splitTags) {
            String[] parts = text.split("[,，、/\\s]+");
            for (String part : parts) {
                if (part == null || part.isBlank()) {
                    continue;
                }
                String token = part.trim();
                for (String key : keys) {
                    if (token.equals(key) || token.contains(key)) {
                        return true;
                    }
                }
                if (keys.contains(SWEET) && "甜".equals(token)) {
                    return true;
                }
                if (keys.contains(SALTY) && "咸".equals(token)) {
                    return true;
                }
            }
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (String key : keys) {
            if (lower.contains(key.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }


    private void runAfterCommit(Runnable task) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    private TastePick findPick(Long familyId, LocalDate date, Long userId) {
        return tastePickMapper.selectOne(new LambdaQueryWrapper<TastePick>()
                .eq(TastePick::getFamilyId, familyId)
                .eq(TastePick::getTasteDate, date)
                .eq(TastePick::getUserId, userId)
                .last("LIMIT 1"));
    }

    private static String normalizeTaste(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("请选择偏甜、偏咸或清淡");
        }
        String t = raw.trim();
        if (ALLOWED.contains(t)) {
            return t;
        }
        if ("甜".equals(t) || "sweet".equalsIgnoreCase(t)) {
            return SWEET;
        }
        if ("咸".equals(t) || "salty".equalsIgnoreCase(t)) {
            return SALTY;
        }
        if ("淡".equals(t) || "light".equalsIgnoreCase(t)) {
            return LIGHT;
        }
        throw new IllegalArgumentException("口味只能是偏甜、偏咸或清淡");
    }

    private static String statusOf(boolean iSubmitted, boolean theySubmitted, User partner) {
        if (partner == null) {
            return "no_partner";
        }
        if (!iSubmitted && !theySubmitted) {
            return "idle";
        }
        if (!iSubmitted) {
            return "waiting_me";
        }
        if (!theySubmitted) {
            return "waiting_partner";
        }
        return "revealed";
    }

    private static String messageOf(boolean iSubmitted, boolean theySubmitted, boolean matched,
                                    User partner, TastePick mine, TastePick theirs) {
        if (partner == null) {
            return "还没有可邀请的家人，等对方加入家庭后再选";
        }
        if (!iSubmitted && !theySubmitted) {
            return "选一个今晚的口味，选完会通知" + displayName(partner) + "来选，双方都选完才揭晓";
        }
        if (!iSubmitted) {
            return displayName(partner) + " 已经选了今日口味，也来选一个，选完一起揭晓";
        }
        if (!theySubmitted) {
            return "已发给" + displayName(partner) + "，等TA来选";
        }
        if (matched) {
            return "心意相通！今天都是「" + mine.getTaste() + "」，点单页会置顶对应口味的菜";
        }
        return "今天口味不太一样：你选了「" + mine.getTaste() + "」，"
                + displayName(partner) + " 选了「" + theirs.getTaste() + "」。也能看到对方选了什么";
    }


    private void ensureRemindAllowed(String key) {
        Long last = lastRemindAt.get(key);
        long now = System.currentTimeMillis();
        if (last != null && now - last < REMIND_COOLDOWN_MS) {
            long waitSec = (REMIND_COOLDOWN_MS - (now - last) + 999) / 1000;
            throw new IllegalArgumentException("刚提醒过，请 " + waitSec + " 秒后再试");
        }
    }

    private void markReminded(String key) {
        lastRemindAt.put(key, System.currentTimeMillis());
    }

    private User requireUser(Long userId) {
        if (userId == null) {
            throw new IllegalArgumentException("请先登录");
        }
        User me = userMapper.selectById(userId);
        if (me == null) {
            throw new IllegalArgumentException("用户不存在");
        }
        return me;
    }

    private static Long familyIdOf(User u) {
        return u.getFamilyId() != null ? u.getFamilyId() : AuthService.DEFAULT_FAMILY_ID;
    }

    private static Map<String, Object> brief(User u) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (u == null) {
            return m;
        }
        m.put("id", u.getId());
        m.put("nickname", displayName(u));
        m.put("role", u.normalizedRole());
        m.put("roleLabel", u.isChef() ? "做餐方" : "点单方");
        return m;
    }

    static String displayName(User u) {
        if (u == null) {
            return "家人";
        }
        if (u.getNickname() != null && !u.getNickname().isBlank()) {
            return u.getNickname().trim();
        }
        return u.isChef() ? "布布" : "点单方";
    }
}
