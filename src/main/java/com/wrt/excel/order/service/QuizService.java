package com.wrt.excel.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.wrt.excel.order.entity.QuizQuestion;
import com.wrt.excel.order.entity.User;
import com.wrt.excel.order.mapper.QuizQuestionMapper;
import com.wrt.excel.order.mapper.UserMapper;
import com.wrt.excel.order.util.LoveZone;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 给对方出题：提交后通知对方来答，答完双方看结果，答中发放少量爱心币（走 CoinService，不走 /api/coin/add）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QuizService {

    public static final int REWARD_COINS = 5;
    public static final int HISTORY_LIMIT_MAX = 30;
    private static final String DEFAULT_TITLE = "今晚想吃什么";

    private final QuizQuestionMapper quizQuestionMapper;
    private final UserMapper userMapper;
    private final AuthService authService;
    private final CoinService coinService;
    private final WechatMpService wechatMpService;

    private static final long REMIND_COOLDOWN_MS = 60_000L;
    private final ConcurrentHashMap<String, Long> lastRemindAt = new ConcurrentHashMap<>();

    public Map<String, Object> overview(Long userId, int limit) {
        User me = requireUser(userId);
        User partner = authService.findFamilyPartner(userId);
        int lim = Math.max(1, Math.min(limit, HISTORY_LIMIT_MAX));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("rewardCoins", REWARD_COINS);
        data.put("defaultTitle", DEFAULT_TITLE);
        data.put("partnerAvailable", partner != null);
        data.put("partner", brief(partner));
        data.put("pendingToAnswer", List.of());
        data.put("waitingForPartner", List.of());
        data.put("history", List.of());
        if (partner == null) {
            data.put("message", "还没有可出题的家人，等对方加入家庭后再玩");
            data.put("canCreate", false);
            return data;
        }

        List<QuizQuestion> pendingToAnswer = quizQuestionMapper.selectList(new LambdaQueryWrapper<QuizQuestion>()
                .eq(QuizQuestion::getAnswererUserId, userId)
                .isNull(QuizQuestion::getAnsweredAt)
                .orderByDesc(QuizQuestion::getCreatedAt));
        List<QuizQuestion> waiting = quizQuestionMapper.selectList(new LambdaQueryWrapper<QuizQuestion>()
                .eq(QuizQuestion::getAskerUserId, userId)
                .isNull(QuizQuestion::getAnsweredAt)
                .orderByDesc(QuizQuestion::getCreatedAt));
        List<QuizQuestion> history = quizQuestionMapper.selectList(new LambdaQueryWrapper<QuizQuestion>()
                .and(w -> w.eq(QuizQuestion::getAskerUserId, userId)
                        .or()
                        .eq(QuizQuestion::getAnswererUserId, userId))
                .isNotNull(QuizQuestion::getAnsweredAt)
                .orderByDesc(QuizQuestion::getAnsweredAt)
                .last("LIMIT " + lim));

        data.put("pendingToAnswer", toViews(pendingToAnswer, userId));
        data.put("waitingForPartner", toViews(waiting, userId));
        data.put("history", toViews(history, userId));
        data.put("canCreate", waiting.isEmpty());
        data.put("message", waiting.isEmpty()
                ? ("出一道题发给" + displayName(partner) + "，答中可得 " + REWARD_COINS + " 爱心币")
                : ("还有一题等" + displayName(partner) + "来答，对方答完后再出新题"));
        return data;
    }

    public Map<String, Object> detail(Long userId, Long quizId) {
        requireUser(userId);
        QuizQuestion q = requireVisible(userId, quizId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("quiz", toView(q, userId));
        return data;
    }

    @Transactional
    public Map<String, Object> create(Long userId, String rawTitle, List<String> rawOptions, String rawCorrect) {
        User me = requireUser(userId);
        User partner = authService.findFamilyPartner(userId);
        if (partner == null || partner.getId() == null) {
            throw new IllegalArgumentException("还没有可出题的家人，等对方加入家庭后再玩");
        }

        long pending = quizQuestionMapper.selectCount(new LambdaQueryWrapper<QuizQuestion>()
                .eq(QuizQuestion::getAskerUserId, userId)
                .eq(QuizQuestion::getAnswererUserId, partner.getId())
                .isNull(QuizQuestion::getAnsweredAt));
        if (pending > 0) {
            QuizQuestion open = quizQuestionMapper.selectOne(new LambdaQueryWrapper<QuizQuestion>()
                    .eq(QuizQuestion::getAskerUserId, userId)
                    .eq(QuizQuestion::getAnswererUserId, partner.getId())
                    .isNull(QuizQuestion::getAnsweredAt)
                    .orderByDesc(QuizQuestion::getCreatedAt)
                    .last("LIMIT 1"));
            if (open != null) {
                final String nickname = displayName(me);
                final boolean toChef = partner.isChef();
                final Long quizId = open.getId();
                final String quizTitle = open.getTitle();
                runAfterCommit(() -> {
                    try {
                        wechatMpService.notifyQuizInvite(quizTitle, nickname, toChef, quizId);
                    } catch (Exception e) {
                        log.warn("出题微信邀请发送失败（已忽略）: {}", e.getMessage());
                    }
                });
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("quiz", toView(open, userId));
                data.put("message", "已发给" + displayName(partner) + "，等TA来答");
                return data;
            }
            throw new IllegalArgumentException("还有一题等对方来答，对方答完后再出新题");
        }

        String title = (rawTitle == null || rawTitle.isBlank()) ? DEFAULT_TITLE : rawTitle.trim();
        if (title.length() > 64) {
            throw new IllegalArgumentException("标题请控制在 64 字以内");
        }
        String[] options = normalizeOptions(rawOptions);
        String correct = normalizeOptionKey(rawCorrect, options);

        QuizQuestion q = new QuizQuestion();
        q.setFamilyId(familyIdOf(me));
        q.setAskerUserId(userId);
        q.setAnswererUserId(partner.getId());
        q.setTitle(title);
        q.setOptionA(options[0]);
        q.setOptionB(options[1]);
        q.setOptionC(options[2]);
        q.setOptionD(options[3]);
        q.setCorrectOption(correct);
        q.setRewardCoins(0);
        q.setRewarded(0);
        q.setCreatedAt(LoveZone.now());
        quizQuestionMapper.insert(q);

        final String nickname = displayName(me);
        final boolean toChef = partner.isChef();
        final Long quizId = q.getId();
        final String quizTitle = title;
        runAfterCommit(() -> {
            try {
                wechatMpService.notifyQuizInvite(quizTitle, nickname, toChef, quizId);
            } catch (Exception e) {
                log.warn("出题微信邀请发送失败（已忽略）: {}", e.getMessage());
            }
        });

        log.info("用户 {} 给 {} 出题 id={}", userId, partner.getId(), q.getId());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("quiz", toView(q, userId));
        data.put("message", "已发给" + displayName(partner) + "，等TA来答");
        return data;
    }

    @Transactional
    public Map<String, Object> answer(Long userId, Long quizId, String rawOption) {
        requireUser(userId);
        if (quizId == null) {
            throw new IllegalArgumentException("缺少题目");
        }
        QuizQuestion q = quizQuestionMapper.selectById(quizId);
        if (q == null || (!userId.equals(q.getAskerUserId()) && !userId.equals(q.getAnswererUserId()))) {
            throw new IllegalArgumentException("题目不存在");
        }
        if (!userId.equals(q.getAnswererUserId())) {
            throw new IllegalArgumentException("这题是你出的，等对方来答");
        }
        if (q.getAnsweredAt() != null) {
            throw new IllegalArgumentException("这题已经答过了");
        }
        String[] options = new String[]{q.getOptionA(), q.getOptionB(), q.getOptionC(), q.getOptionD()};
        String answer = normalizeOptionKey(rawOption, options);
        boolean correct = answer.equalsIgnoreCase(q.getCorrectOption());
        q.setAnswerOption(answer);
        q.setAnsweredAt(LoveZone.now());
        q.setIsCorrect(correct ? 1 : 0);

        int coins = 0;
        if (correct && (q.getRewarded() == null || q.getRewarded() == 0)) {
            coins = REWARD_COINS;
            coinService.addCoins(userId, coins, "答对「" + q.getTitle() + "」", "quiz");
            q.setRewardCoins(coins);
            q.setRewarded(1);
        }
        quizQuestionMapper.updateById(q);

        User asker = userMapper.selectById(q.getAskerUserId());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("quiz", toView(q, userId));
        data.put("correct", correct);
        data.put("coinsAwarded", coins);
        if (correct) {
            data.put("message", coins > 0
                    ? ("答对了！获得 " + coins + " 爱心币")
                    : "答对了！");
        } else {
            data.put("message", "没答中。正确答案是「"
                    + optionText(q, q.getCorrectOption()) + "」，"
                    + displayName(asker) + " 出的这道题你们都可以看到结果");
        }
        return data;
    }


    /**
     * 自己出的题对方还未答时，再次发送公众号邀请，并让对方打开 App 时重新弹出提醒。
     */
    @Transactional
    public Map<String, Object> remind(Long userId, Long quizId) {
        User me = requireUser(userId);
        QuizQuestion q;
        if (quizId != null) {
            q = requireVisible(userId, quizId);
        } else {
            q = quizQuestionMapper.selectOne(new LambdaQueryWrapper<QuizQuestion>()
                    .eq(QuizQuestion::getAskerUserId, userId)
                    .isNull(QuizQuestion::getAnsweredAt)
                    .orderByDesc(QuizQuestion::getCreatedAt)
                    .last("LIMIT 1"));
            if (q == null) {
                throw new IllegalArgumentException("没有等待对方来答的题");
            }
        }
        if (!userId.equals(q.getAskerUserId())) {
            throw new IllegalArgumentException("只能提醒你出的题");
        }
        if (q.getAnsweredAt() != null) {
            throw new IllegalArgumentException("对方已经答过了");
        }
        User answerer = userMapper.selectById(q.getAnswererUserId());
        if (answerer == null) {
            throw new IllegalArgumentException("还没有可邀请的家人");
        }
        String key = "quiz:" + q.getId();
        ensureRemindAllowed(key);
        // updateById 默认不写 null，必须显式清空，对方打开 App 才会再次弹出邀请。
        quizQuestionMapper.update(null, new LambdaUpdateWrapper<QuizQuestion>()
                .eq(QuizQuestion::getId, q.getId())
                .setSql("invite_seen_at = NULL"));
        q.setInviteSeenAt(null);
        final String nickname = displayName(me);
        final boolean toChef = answerer.isChef();
        final Long id = q.getId();
        final String quizTitle = q.getTitle();
        runAfterCommit(() -> {
            try {
                wechatMpService.notifyQuizInvite(quizTitle, nickname, toChef, id);
            } catch (Exception e) {
                log.warn("出题再次提醒发送失败（已忽略）: {}", e.getMessage());
            }
        });
        markReminded(key);
        log.info("用户 {} 再次提醒出题 id={}", userId, q.getId());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("quiz", toView(q, userId));
        data.put("message", "已再次提醒" + displayName(answerer) + "，请TA查看微信公众号或打开 App");
        return data;
    }

    public Map<String, Object> pendingInvite(Long userId) {
        requireUser(userId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("hasInvite", false);
        QuizQuestion q = quizQuestionMapper.selectOne(new LambdaQueryWrapper<QuizQuestion>()
                .eq(QuizQuestion::getAnswererUserId, userId)
                .isNull(QuizQuestion::getAnsweredAt)
                .isNull(QuizQuestion::getInviteSeenAt)
                .orderByAsc(QuizQuestion::getCreatedAt)
                .last("LIMIT 1"));
        if (q == null) {
            return data;
        }
        User asker = userMapper.selectById(q.getAskerUserId());
        data.put("hasInvite", true);
        data.put("type", "quiz");
        data.put("id", q.getId());
        data.put("title", q.getTitle());
        data.put("partnerNickname", displayName(asker));
        data.put("message", displayName(asker) + " 出了一题，来答一下");
        data.put("jumpPath", "/quiz?id=" + q.getId());
        return data;
    }

    @Transactional
    public void ackInvite(Long userId, Long quizId) {
        requireUser(userId);
        LambdaQueryWrapper<QuizQuestion> w = new LambdaQueryWrapper<QuizQuestion>()
                .eq(QuizQuestion::getAnswererUserId, userId)
                .isNull(QuizQuestion::getAnsweredAt)
                .isNull(QuizQuestion::getInviteSeenAt);
        if (quizId != null) {
            w.eq(QuizQuestion::getId, quizId);
        } else {
            w.orderByAsc(QuizQuestion::getCreatedAt).last("LIMIT 1");
        }
        QuizQuestion q = quizQuestionMapper.selectOne(w);
        if (q == null) {
            return;
        }
        q.setInviteSeenAt(LoveZone.now());
        quizQuestionMapper.updateById(q);
    }

    private QuizQuestion requireVisible(Long userId, Long quizId) {
        if (quizId == null) {
            throw new IllegalArgumentException("缺少题目");
        }
        QuizQuestion q = quizQuestionMapper.selectById(quizId);
        if (q == null || (!userId.equals(q.getAskerUserId()) && !userId.equals(q.getAnswererUserId()))) {
            throw new IllegalArgumentException("题目不存在");
        }
        return q;
    }

    private List<Map<String, Object>> toViews(List<QuizQuestion> list, Long viewerId) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (list == null) {
            return out;
        }
        for (QuizQuestion q : list) {
            out.add(toView(q, viewerId));
        }
        return out;
    }

    /**
     * 揭晓前：答题方看不到正确答案；出题方可以看到自己设的答案，但看不到「对方选了什么」（尚未作答）。
     */
    private Map<String, Object> toView(QuizQuestion q, Long viewerId) {
        Map<String, Object> m = new LinkedHashMap<>();
        boolean answered = q.getAnsweredAt() != null;
        boolean isAsker = viewerId != null && viewerId.equals(q.getAskerUserId());
        boolean isAnswerer = viewerId != null && viewerId.equals(q.getAnswererUserId());
        boolean revealAnswer = answered || isAsker;

        m.put("id", q.getId());
        m.put("title", q.getTitle());
        m.put("options", optionMaps(q));
        m.put("answered", answered);
        m.put("isAsker", isAsker);
        m.put("isAnswerer", isAnswerer);
        m.put("canRemind", isAsker && !answered);
        m.put("askerNickname", displayName(userMapper.selectById(q.getAskerUserId())));
        m.put("answererNickname", displayName(userMapper.selectById(q.getAnswererUserId())));
        m.put("createdAt", q.getCreatedAt());
        m.put("answeredAt", q.getAnsweredAt());
        m.put("myRole", isAsker ? "asker" : (isAnswerer ? "answerer" : "other"));

        if (revealAnswer) {
            m.put("correctOption", q.getCorrectOption());
            m.put("correctText", optionText(q, q.getCorrectOption()));
        } else {
            m.put("correctOption", null);
            m.put("correctText", null);
        }
        if (answered) {
            m.put("answerOption", q.getAnswerOption());
            m.put("answerText", optionText(q, q.getAnswerOption()));
            m.put("isCorrect", q.getIsCorrect() != null && q.getIsCorrect() == 1);
            m.put("rewardCoins", q.getRewardCoins() == null ? 0 : q.getRewardCoins());
        } else {
            m.put("answerOption", null);
            m.put("answerText", null);
            m.put("isCorrect", null);
            m.put("rewardCoins", 0);
        }
        return m;
    }

    private static List<Map<String, String>> optionMaps(QuizQuestion q) {
        List<Map<String, String>> list = new ArrayList<>();
        addOption(list, "A", q.getOptionA());
        addOption(list, "B", q.getOptionB());
        addOption(list, "C", q.getOptionC());
        addOption(list, "D", q.getOptionD());
        return list;
    }

    private static void addOption(List<Map<String, String>> list, String key, String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        Map<String, String> m = new LinkedHashMap<>();
        m.put("key", key);
        m.put("text", text);
        list.add(m);
    }

    private static String optionText(QuizQuestion q, String key) {
        if (key == null) {
            return "";
        }
        switch (key.toUpperCase(Locale.ROOT)) {
            case "A":
                return q.getOptionA();
            case "B":
                return q.getOptionB();
            case "C":
                return q.getOptionC();
            case "D":
                return q.getOptionD();
            default:
                return "";
        }
    }

    private static String[] normalizeOptions(List<String> rawOptions) {
        if (rawOptions == null) {
            throw new IllegalArgumentException("请至少填写两个选项");
        }
        List<String> cleaned = new ArrayList<>();
        for (String raw : rawOptions) {
            if (raw == null) {
                continue;
            }
            String t = raw.trim();
            if (t.isEmpty()) {
                continue;
            }
            if (t.length() > 64) {
                throw new IllegalArgumentException("选项请控制在 64 字以内");
            }
            cleaned.add(t);
            if (cleaned.size() == 4) {
                break;
            }
        }
        if (cleaned.size() < 2) {
            throw new IllegalArgumentException("请至少填写两个选项");
        }
        String[] options = new String[4];
        for (int i = 0; i < cleaned.size(); i++) {
            options[i] = cleaned.get(i);
        }
        return options;
    }

    private static String normalizeOptionKey(String raw, String[] options) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("请选择一个正确答案");
        }
        String key = raw.trim().toUpperCase(Locale.ROOT);
        if (key.length() > 1 && key.startsWith("OPTION")) {
            key = key.substring("OPTION".length());
        }
        int idx = "ABCD".indexOf(key);
        if (idx < 0 && key.length() == 1 && Character.isDigit(key.charAt(0))) {
            idx = key.charAt(0) - '1';
            if (idx >= 0 && idx < 4) {
                key = String.valueOf("ABCD".charAt(idx));
            } else {
                idx = -1;
            }
        }
        if (idx < 0 || idx >= 4 || options[idx] == null || options[idx].isBlank()) {
            throw new IllegalArgumentException("请在已填写的选项里选择一项");
        }
        return key;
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
