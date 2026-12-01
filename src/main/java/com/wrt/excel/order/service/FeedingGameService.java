package com.wrt.excel.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.wrt.excel.order.entity.FeedingGameRecord;
import com.wrt.excel.order.entity.User;
import com.wrt.excel.order.mapper.FeedingGameRecordMapper;
import com.wrt.excel.order.mapper.UserMapper;
import com.wrt.excel.order.util.LoveZone;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 喂食大作战游戏服务（给家庭里的对方喂食）
 */
@Slf4j
@Service
public class FeedingGameService {

    @Autowired
    private FeedingGameRecordMapper feedingGameRecordMapper;

    @Autowired
    private AuthService authService;

    @Autowired
    private UserMapper userMapper;

    /** 一键回喂：一口的分数由服务端决定，不采用客户端计分。 */
    public static final int QUICK_FEED_SCORE = 10;
    public static final int QUICK_FEED_FOOD_COUNT = 1;
    public static final int QUICK_FEED_DURATION = 1;

    public User findPartner(Long userId) {
        return authService.findFamilyPartner(userId);
    }

    /**
     * 一键回喂，走与正常喂食相同的保存逻辑，分数由服务端写入。
     */
    public FeedingGameRecord saveQuickFeed(Long userId) {
        FeedingGameRecord record = new FeedingGameRecord();
        record.setUserId(userId);
        record.setScore(QUICK_FEED_SCORE);
        record.setDuration(QUICK_FEED_DURATION);
        record.setFoodCount(QUICK_FEED_FOOD_COUNT);
        record.setDarkFoodCount(0);
        record.setUnlockedEffect(getUnlockedEffect(QUICK_FEED_SCORE));
        return saveGameRecord(record);
    }

    /**
     * 当前用户尚未看过的被喂记录（seen_at 为空），按时间从早到晚。
     */
    public List<FeedingGameRecord> listUnreadReceived(Long userId, int limit) {
        if (userId == null) {
            return List.of();
        }
        int lim = limit <= 0 ? 1 : Math.min(limit, 20);
        LambdaQueryWrapper<FeedingGameRecord> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(FeedingGameRecord::getTargetUserId, userId)
               .isNull(FeedingGameRecord::getSeenAt)
               .orderByAsc(FeedingGameRecord::getCreatedAt)
               .last("LIMIT " + lim);
        List<FeedingGameRecord> list = feedingGameRecordMapper.selectList(wrapper);
        decorateNames(list);
        return list;
    }

    /**
     * 将被喂记录标记为已读。仅目标用户可标记，已读则原样成功。
     */
    public boolean ackReceived(Long userId, Long recordId) {
        if (userId == null || recordId == null) {
            throw new IllegalArgumentException("缺少记录");
        }
        FeedingGameRecord rec = feedingGameRecordMapper.selectById(recordId);
        if (rec == null || rec.getTargetUserId() == null || !rec.getTargetUserId().equals(userId)) {
            throw new IllegalArgumentException("无权标记该喂食");
        }
        if (rec.getSeenAt() != null) {
            return true;
        }
        LambdaUpdateWrapper<FeedingGameRecord> upd = new LambdaUpdateWrapper<>();
        upd.eq(FeedingGameRecord::getId, recordId)
           .eq(FeedingGameRecord::getTargetUserId, userId)
           .isNull(FeedingGameRecord::getSeenAt)
           .set(FeedingGameRecord::getSeenAt, LoveZone.now());
        feedingGameRecordMapper.update(null, upd);
        return true;
    }

    /**
     * 保存游戏记录。必须有可喂的对方，由服务端写入 targetUserId，不信任客户端。
     */
    public FeedingGameRecord saveGameRecord(FeedingGameRecord record) {
        if (record.getUserId() == null) {
            throw new IllegalArgumentException("用户未登录");
        }
        User partner = findPartner(record.getUserId());
        if (partner == null || partner.getId() == null) {
            throw new IllegalArgumentException("还没有可喂的家人，等对方加入家庭后再玩");
        }
        record.setTargetUserId(partner.getId());
        if (record.getCreatedAt() == null) {
            record.setCreatedAt(LoveZone.now());
        }
        feedingGameRecordMapper.insert(record);
        record.setFeederNickname(displayName(userMapper.selectById(record.getUserId())));
        record.setTargetNickname(displayName(partner));
        log.info("用户 {} 喂了 {}，得分: {}", record.getUserId(), partner.getId(), record.getScore());
        return record;
    }

    public List<FeedingGameRecord> getUserGameHistory(Long userId, int limit) {
        LambdaQueryWrapper<FeedingGameRecord> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(FeedingGameRecord::getUserId, userId)
               .orderByDesc(FeedingGameRecord::getCreatedAt)
               .last("LIMIT " + limit);
        List<FeedingGameRecord> list = feedingGameRecordMapper.selectList(wrapper);
        decorateNames(list);
        return list;
    }

    public FeedingGameRecord getUserBestScore(Long userId) {
        LambdaQueryWrapper<FeedingGameRecord> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(FeedingGameRecord::getUserId, userId)
               .orderByDesc(FeedingGameRecord::getScore)
               .last("LIMIT 1");
        FeedingGameRecord rec = feedingGameRecordMapper.selectOne(wrapper);
        if (rec != null) {
            decorateNames(List.of(rec));
        }
        return rec;
    }

    public Map<String, Object> getUserStats(Long userId) {
        Map<String, Object> stats = new HashMap<>();

        LambdaQueryWrapper<FeedingGameRecord> totalWrapper = new LambdaQueryWrapper<>();
        totalWrapper.eq(FeedingGameRecord::getUserId, userId);
        Long totalGames = feedingGameRecordMapper.selectCount(totalWrapper);
        stats.put("totalGames", totalGames);

        FeedingGameRecord bestRecord = getUserBestScore(userId);
        if (bestRecord != null) {
            stats.put("bestScore", bestRecord.getScore());
            stats.put("bestEffect", bestRecord.getUnlockedEffect());
        } else {
            stats.put("bestScore", 0);
            stats.put("bestEffect", "无");
        }

        FeedingGameRecord last = latest(userId);
        if (last != null) {
            stats.put("lastScore", last.getScore());
            stats.put("lastAt", last.getCreatedAt());
        } else {
            stats.put("lastScore", 0);
            stats.put("lastAt", null);
        }

        if (totalGames > 0) {
            LambdaQueryWrapper<FeedingGameRecord> scoreWrapper = new LambdaQueryWrapper<>();
            scoreWrapper.eq(FeedingGameRecord::getUserId, userId)
                       .select(FeedingGameRecord::getScore);
            List<FeedingGameRecord> records = feedingGameRecordMapper.selectList(scoreWrapper);
            double avgScore = records.stream()
                    .mapToInt(r -> r.getScore() == null ? 0 : r.getScore())
                    .average()
                    .orElse(0.0);
            stats.put("avgScore", Math.round(avgScore * 100.0) / 100.0);
        } else {
            stats.put("avgScore", 0.0);
        }

        return stats;
    }

    /**
     * 双方对战概览：自己与对方的最高分 / 最近局，以及互动记录。
     */
    public Map<String, Object> getOverview(Long userId, int limit) {
        int lim = limit <= 0 ? 8 : Math.min(limit, 30);
        Map<String, Object> data = new LinkedHashMap<>();
        User me = userMapper.selectById(userId);
        User partner = findPartner(userId);
        data.put("me", userBrief(me));
        if (partner == null) {
            data.put("partner", null);
            data.put("partnerAvailable", false);
            data.put("message", "还没有可喂的家人，等对方加入家庭后再玩。现在不能假装在喂。");
        } else {
            data.put("partner", userBrief(partner));
            data.put("partnerAvailable", true);
            data.put("message", "给" + displayName(partner) + "喂食");
        }
        data.put("myStats", getUserStats(userId));
        data.put("partnerStats", partner == null ? null : getUserStats(partner.getId()));
        data.put("myRecent", getUserGameHistory(userId, lim));
        data.put("partnerRecent", partner == null ? List.of() : getUserGameHistory(partner.getId(), lim));

        List<FeedingGameRecord> interactions = new ArrayList<>();
        if (partner != null) {
            LambdaQueryWrapper<FeedingGameRecord> w = new LambdaQueryWrapper<>();
            w.and(q -> q
                    .eq(FeedingGameRecord::getUserId, userId)
                    .or()
                    .eq(FeedingGameRecord::getUserId, partner.getId())
                    .or()
                    .eq(FeedingGameRecord::getTargetUserId, userId)
                    .or()
                    .eq(FeedingGameRecord::getTargetUserId, partner.getId()))
             .orderByDesc(FeedingGameRecord::getCreatedAt)
             .last("LIMIT " + lim);
            interactions = feedingGameRecordMapper.selectList(w);
            decorateNames(interactions);
        }
        data.put("interactions", interactions);
        return data;
    }

    public String getUnlockedEffect(int score) {
        if (score >= 500) {
            return "传说级喂食大师 - 解锁彩虹特效";
        } else if (score >= 400) {
            return "史诗级喂食者 - 解锁金色光晕";
        } else if (score >= 300) {
            return "钻石级美食家 - 解锁星光闪烁";
        } else if (score >= 200) {
            return "黄金级吃货 - 解锁爱心飘浮";
        } else if (score >= 100) {
            return "白银级品尝者 - 解锁彩色背景";
        } else {
            return "新手玩家 - 继续努力";
        }
    }

    private FeedingGameRecord latest(Long userId) {
        LambdaQueryWrapper<FeedingGameRecord> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(FeedingGameRecord::getUserId, userId)
               .orderByDesc(FeedingGameRecord::getCreatedAt)
               .last("LIMIT 1");
        return feedingGameRecordMapper.selectOne(wrapper);
    }

    private void decorateNames(List<FeedingGameRecord> list) {
        if (list == null || list.isEmpty()) return;
        Map<Long, String> names = new HashMap<>();
        for (FeedingGameRecord r : list) {
            if (r.getUserId() != null && !names.containsKey(r.getUserId())) {
                names.put(r.getUserId(), displayName(userMapper.selectById(r.getUserId())));
            }
            if (r.getTargetUserId() != null && !names.containsKey(r.getTargetUserId())) {
                names.put(r.getTargetUserId(), displayName(userMapper.selectById(r.getTargetUserId())));
            }
        }
        for (FeedingGameRecord r : list) {
            r.setFeederNickname(names.get(r.getUserId()));
            r.setTargetNickname(names.get(r.getTargetUserId()));
        }
    }

    private static Map<String, Object> userBrief(User u) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (u == null) return m;
        m.put("id", u.getId());
        m.put("nickname", displayName(u));
        m.put("role", u.normalizedRole());
        m.put("roleLabel", u.isChef() ? "做餐方" : "点单方");
        return m;
    }

    private static String displayName(User u) {
        if (u == null) return "家人";
        if (u.getNickname() != null && !u.getNickname().isBlank()) {
            return u.getNickname().trim();
        }
        return u.isChef() ? "布布" : "点单方";
    }
}
