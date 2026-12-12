package com.wrt.excel.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wrt.excel.order.entity.Achievement;
import com.wrt.excel.order.entity.Dish;
import com.wrt.excel.order.entity.Order;
import com.wrt.excel.order.entity.OrderItem;
import com.wrt.excel.order.entity.User;
import com.wrt.excel.order.entity.UserAchievement;
import com.wrt.excel.order.mapper.AchievementMapper;
import com.wrt.excel.order.mapper.DishMapper;
import com.wrt.excel.order.mapper.OrderItemMapper;
import com.wrt.excel.order.mapper.OrderMapper;
import com.wrt.excel.order.mapper.UserAchievementMapper;
import com.wrt.excel.order.mapper.UserMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 成就服务（点单方 / 做餐方分轨）
 */
@Slf4j
@Service
public class AchievementService {

    @Autowired
    private AchievementMapper achievementMapper;

    @Autowired
    private UserAchievementMapper userAchievementMapper;

    @Autowired
    private OrderMapper orderMapper;

    @Autowired
    private CoinService coinService;

    @Autowired
    private DishMapper dishMapper;

    @Autowired
    private OrderItemMapper orderItemMapper;

    @Autowired
    private UserMapper userMapper;

    @Lazy
    @Autowired
    private DreamService dreamService;

    /**
     * 检查并解锁成就（下单后 / 出餐完成后调用）
     */
    @Transactional
    public List<Achievement> checkAndUnlockAchievements(Long userId) {
        log.info("开始检查用户 {} 的成就解锁条件", userId);
        List<Achievement> unlockedAchievements = new ArrayList<>();
        if (userId == null) {
            return unlockedAchievements;
        }

        User user = userMapper.selectById(userId);
        String role = user == null ? User.ROLE_ORDERER : user.normalizedRole();

        List<Achievement> candidates = listActiveForRole(role);
        for (Achievement achievement : candidates) {
            if (isAchievementUnlocked(userId, achievement.getId())) {
                continue;
            }
            if (evaluate(userId, role, achievement)) {
                unlockAchievement(userId, achievement.getId());
                unlockedAchievements.add(achievement);
                grantReward(userId, achievement);
                log.info("用户 {} 解锁成就: {}", userId, achievement.getName());
            }
        }
        return unlockedAchievements;
    }

    /**
     * 订单完成后：给点单方 + 同家庭做餐方各检查一遍
     */
    @Transactional
    public void checkAfterOrderCompleted(Order order) {
        if (order == null) {
            return;
        }
        try {
            if (order.getUserId() != null) {
                checkAndUnlockAchievements(order.getUserId());
            }
        } catch (Exception e) {
            log.error("点单方成就检查失败: {}", e.getMessage());
        }

        Long familyId = null;
        if (order.getUserId() != null) {
            User orderer = userMapper.selectById(order.getUserId());
            if (orderer != null) {
                familyId = orderer.getFamilyId();
            }
        }
        LambdaQueryWrapper<User> uw = new LambdaQueryWrapper<>();
        uw.eq(User::getRole, User.ROLE_CHEF);
        if (familyId != null) {
            uw.eq(User::getFamilyId, familyId);
        }
        List<User> chefs = userMapper.selectList(uw);
        // 兼容旧 ADMIN 角色
        if (chefs == null || chefs.isEmpty()) {
            LambdaQueryWrapper<User> uw2 = new LambdaQueryWrapper<>();
            uw2.eq(User::getRole, "ADMIN");
            if (familyId != null) {
                uw2.eq(User::getFamilyId, familyId);
            }
            chefs = userMapper.selectList(uw2);
        }
        if (chefs == null) {
            return;
        }
        for (User chef : chefs) {
            if (chef == null || chef.getId() == null) continue;
            // 避免重复给同一人检查（点单方若误标 CHEF）
            if (order.getUserId() != null && order.getUserId().equals(chef.getId())) continue;
            try {
                checkAndUnlockAchievements(chef.getId());
            } catch (Exception e) {
                log.error("做餐方成就检查失败 userId={}: {}", chef.getId(), e.getMessage());
            }
        }
    }

    private boolean evaluate(Long userId, String role, Achievement achievement) {
        String type = achievement.getConditionType() == null ? "" : achievement.getConditionType();
        int value = achievement.getConditionValue() == null ? 0 : achievement.getConditionValue();
        switch (type) {
            case "order_count":
                return checkOrderCount(userId, value);
            case "consecutive_days":
                return checkConsecutiveDays(userId, value);
            case "try_all_dishes":
                return checkTryAllDishes(userId);
            case "special_dish":
                return checkSpecialDish(userId);
            case "cook_count":
                return checkCookCount(userId, value);
            case "cook_consecutive_days":
                return checkCookConsecutiveDays(userId, value);
            case "dream_consecutive_days":
                return checkDreamConsecutiveDays(userId, value);
            default:
                log.warn("未知的成就条件类型: {}", type);
                return false;
        }
    }

    private boolean checkDreamConsecutiveDays(Long userId, int requiredDays) {
        try {
            return dreamService.consecutiveDreamDays(userId) >= requiredDays;
        } catch (Exception e) {
            log.warn("记梦连续天数检查失败: {}", e.getMessage());
            return false;
        }
    }

    private List<Achievement> listActiveForRole(String role) {
        LambdaQueryWrapper<Achievement> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Achievement::getIsActive, 1);
        List<Achievement> all = achievementMapper.selectList(wrapper);
        if (all == null) return Collections.emptyList();
        String r = role == null ? User.ROLE_ORDERER : role;
        return all.stream().filter(a -> matchesRole(a, r)).collect(Collectors.toList());
    }

    private boolean matchesRole(Achievement a, String role) {
        String tr = a.getTargetRole();
        if (tr == null || tr.isBlank()) {
            tr = inferRoleFromCondition(a.getConditionType());
        }
        if ("ALL".equalsIgnoreCase(tr)) return true;
        return tr.equalsIgnoreCase(role);
    }

    private String inferRoleFromCondition(String type) {
        if (type == null) return User.ROLE_ORDERER;
        if (type.startsWith("cook_")) return User.ROLE_CHEF;
        return User.ROLE_ORDERER;
    }

    private boolean checkOrderCount(Long userId, int requiredCount) {
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Order::getUserId, userId).eq(Order::getStatus, "completed");
        Long count = orderMapper.selectCount(wrapper);
        return count != null && count >= requiredCount;
    }

    private boolean checkConsecutiveDays(Long userId, int requiredDays) {
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Order::getUserId, userId)
                .eq(Order::getStatus, "completed")
                .orderByDesc(Order::getCreatedAt);
        List<Order> orders = orderMapper.selectList(wrapper);
        return consecutiveDaysFrom(orders, requiredDays, true) >= requiredDays;
    }

    /** 做餐方：按家庭已完成订单数（同家庭点单都算） */
    private boolean checkCookCount(Long userId, int requiredCount) {
        Set<Long> ordererIds = familyOrdererIds(userId);
        if (ordererIds.isEmpty()) {
            // 兜底：全表已完成
            LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(Order::getStatus, "completed");
            Long count = orderMapper.selectCount(wrapper);
            return count != null && count >= requiredCount;
        }
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<>();
        wrapper.in(Order::getUserId, ordererIds).eq(Order::getStatus, "completed");
        Long count = orderMapper.selectCount(wrapper);
        return count != null && count >= requiredCount;
    }

    private boolean checkCookConsecutiveDays(Long userId, int requiredDays) {
        Set<Long> ordererIds = familyOrdererIds(userId);
        LambdaQueryWrapper<Order> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(Order::getStatus, "completed");
        if (!ordererIds.isEmpty()) {
            wrapper.in(Order::getUserId, ordererIds);
        }
        wrapper.orderByDesc(Order::getUpdatedAt);
        List<Order> orders = orderMapper.selectList(wrapper);
        return consecutiveDaysFrom(orders, requiredDays, false) >= requiredDays;
    }

    private Set<Long> familyOrdererIds(Long chefUserId) {
        Set<Long> ids = new HashSet<>();
        User chef = userMapper.selectById(chefUserId);
        if (chef == null || chef.getFamilyId() == null) {
            return ids;
        }
        LambdaQueryWrapper<User> uw = new LambdaQueryWrapper<>();
        uw.eq(User::getFamilyId, chef.getFamilyId());
        List<User> members = userMapper.selectList(uw);
        if (members == null) return ids;
        for (User u : members) {
            if (u != null && u.getId() != null && u.isOrderer()) {
                ids.add(u.getId());
            }
        }
        // 若角色标乱，至少把非自己的都算上
        if (ids.isEmpty()) {
            for (User u : members) {
                if (u != null && u.getId() != null && !u.getId().equals(chefUserId)) {
                    ids.add(u.getId());
                }
            }
        }
        return ids;
    }

    private int consecutiveDaysFrom(List<Order> orders, int requiredDays, boolean useCreatedAt) {
        if (orders == null || orders.isEmpty()) {
            return 0;
        }
        TreeSet<LocalDate> uniqueDates = new TreeSet<>();
        for (Order order : orders) {
            LocalDateTime ts = useCreatedAt ? order.getCreatedAt() : order.getUpdatedAt();
            if (ts == null) ts = order.getCreatedAt();
            if (ts != null) uniqueDates.add(ts.toLocalDate());
        }
        if (uniqueDates.isEmpty()) return 0;

        LocalDate today = LocalDate.now();
        LocalDate lastDate = uniqueDates.last();
        if (lastDate.isBefore(today.minusDays(1))) {
            return 0;
        }
        int consecutiveDays = 1;
        LocalDate currentDate = lastDate;
        while (consecutiveDays < requiredDays) {
            currentDate = currentDate.minusDays(1);
            if (uniqueDates.contains(currentDate)) {
                consecutiveDays++;
            } else {
                break;
            }
        }
        return consecutiveDays;
    }

    private boolean checkTryAllDishes(Long userId) {
        LambdaQueryWrapper<Dish> dishWrapper = new LambdaQueryWrapper<>();
        dishWrapper.eq(Dish::getIsSoldOut, 0);
        List<Dish> allDishes = dishMapper.selectList(dishWrapper);
        if (allDishes == null || allDishes.isEmpty()) {
            return false;
        }
        Set<Long> allDishIds = allDishes.stream().map(Dish::getId).collect(Collectors.toSet());

        LambdaQueryWrapper<Order> orderWrapper = new LambdaQueryWrapper<>();
        orderWrapper.eq(Order::getUserId, userId).eq(Order::getStatus, "completed");
        List<Order> completedOrders = orderMapper.selectList(orderWrapper);
        Set<Long> orderedDishIds = new HashSet<>();
        for (Order order : completedOrders) {
            LambdaQueryWrapper<OrderItem> itemWrapper = new LambdaQueryWrapper<>();
            itemWrapper.eq(OrderItem::getOrderId, order.getId());
            List<OrderItem> items = orderItemMapper.selectList(itemWrapper);
            if (items != null) {
                items.forEach(item -> orderedDishIds.add(item.getDishId()));
            }
        }
        return orderedDishIds.containsAll(allDishIds);
    }

    private boolean checkSpecialDish(Long userId) {
        return false;
    }

    private boolean isAchievementUnlocked(Long userId, Long achievementId) {
        LambdaQueryWrapper<UserAchievement> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(UserAchievement::getUserId, userId)
                .eq(UserAchievement::getAchievementId, achievementId)
                .eq(UserAchievement::getIsUnlocked, 1);
        return userAchievementMapper.selectCount(wrapper) > 0;
    }

    private void unlockAchievement(Long userId, Long achievementId) {
        UserAchievement userAchievement = new UserAchievement();
        userAchievement.setUserId(userId);
        userAchievement.setAchievementId(achievementId);
        userAchievement.setUnlockedAt(LocalDateTime.now());
        userAchievement.setIsUnlocked(1);
        userAchievementMapper.insert(userAchievement);
    }

    private void grantReward(Long userId, Achievement achievement) {
        if (achievement.getRewardCoins() != null && achievement.getRewardCoins() > 0) {
            coinService.addCoins(userId, achievement.getRewardCoins(),
                    "成就奖励: " + achievement.getName(), "achievement");
            log.info("用户 {} 获得成就奖励: {} 爱心币", userId, achievement.getRewardCoins());
        }
    }

    public List<Map<String, Object>> getUserUnlockedAchievements(Long userId) {
        User user = userMapper.selectById(userId);
        String role = user == null ? User.ROLE_ORDERER : user.normalizedRole();

        LambdaQueryWrapper<UserAchievement> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(UserAchievement::getUserId, userId)
                .eq(UserAchievement::getIsUnlocked, 1)
                .orderByDesc(UserAchievement::getUnlockedAt);
        List<UserAchievement> userAchievements = userAchievementMapper.selectList(wrapper);

        List<Map<String, Object>> result = new ArrayList<>();
        for (UserAchievement ua : userAchievements) {
            Achievement achievement = achievementMapper.selectById(ua.getAchievementId());
            if (achievement == null || !matchesRole(achievement, role)) continue;
            result.add(toMap(achievement, true, ua.getUnlockedAt()));
        }
        return result;
    }

    public List<Map<String, Object>> getAllAchievementsWithStatus(Long userId) {
        User user = userMapper.selectById(userId);
        String role = user == null ? User.ROLE_ORDERER : user.normalizedRole();
        List<Achievement> list = listActiveForRole(role);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Achievement achievement : list) {
            boolean unlocked = isAchievementUnlocked(userId, achievement.getId());
            LocalDateTime unlockedAt = null;
            if (unlocked) {
                LambdaQueryWrapper<UserAchievement> uaWrapper = new LambdaQueryWrapper<>();
                uaWrapper.eq(UserAchievement::getUserId, userId)
                        .eq(UserAchievement::getAchievementId, achievement.getId());
                UserAchievement ua = userAchievementMapper.selectOne(uaWrapper);
                if (ua != null) unlockedAt = ua.getUnlockedAt();
            }
            result.add(toMap(achievement, unlocked, unlockedAt));
        }
        // 分类 + 未解锁靠后
        result.sort((a, b) -> {
            String ca = String.valueOf(a.getOrDefault("category", ""));
            String cb = String.valueOf(b.getOrDefault("category", ""));
            int c = ca.compareTo(cb);
            if (c != 0) return c;
            boolean ua = Boolean.TRUE.equals(a.get("isUnlocked"));
            boolean ub = Boolean.TRUE.equals(b.get("isUnlocked"));
            if (ua != ub) return ua ? -1 : 1;
            return Long.compare(((Number) a.get("id")).longValue(), ((Number) b.get("id")).longValue());
        });
        return result;
    }

    private Map<String, Object> toMap(Achievement achievement, boolean unlocked, LocalDateTime unlockedAt) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", achievement.getId());
        map.put("name", achievement.getName());
        map.put("description", achievement.getDescription());
        map.put("icon", achievement.getIcon());
        map.put("conditionType", achievement.getConditionType());
        map.put("conditionValue", achievement.getConditionValue());
        map.put("reward", achievement.getReward());
        map.put("rewardCoins", achievement.getRewardCoins());
        map.put("targetRole", achievement.getTargetRole() == null
                ? inferRoleFromCondition(achievement.getConditionType())
                : achievement.getTargetRole());
        map.put("category", achievement.getCategory() == null ? "日常" : achievement.getCategory());
        map.put("isUnlocked", unlocked);
        if (unlocked && unlockedAt != null) {
            map.put("unlockedAt", unlockedAt);
        }
        return map;
    }

    public Map<String, Object> getAchievementStats(Long userId) {
        User user = userMapper.selectById(userId);
        String role = user == null ? User.ROLE_ORDERER : user.normalizedRole();
        List<Achievement> visible = listActiveForRole(role);
        long totalAchievements = visible.size();
        long unlockedCount = 0;
        for (Achievement a : visible) {
            if (isAchievementUnlocked(userId, a.getId())) unlockedCount++;
        }
        double completionRate = totalAchievements > 0
                ? (double) unlockedCount / totalAchievements * 100 : 0;
        Map<String, Object> stats = new HashMap<>();
        stats.put("totalAchievements", totalAchievements);
        stats.put("total", totalAchievements);
        stats.put("totalCount", totalAchievements);
        stats.put("unlockedCount", unlockedCount);
        stats.put("unlocked", unlockedCount);
        stats.put("completionRate", String.format("%.1f", completionRate));
        stats.put("role", role);
        return stats;
    }

    public Map<String, Object> getGlobalAchievementStats() {
        Map<String, Object> stats = new HashMap<>();
        LambdaQueryWrapper<Achievement> allWrapper = new LambdaQueryWrapper<>();
        allWrapper.eq(Achievement::getIsActive, 1);
        long totalAchievements = achievementMapper.selectCount(allWrapper);

        LambdaQueryWrapper<UserAchievement> unlockedWrapper = new LambdaQueryWrapper<>();
        unlockedWrapper.eq(UserAchievement::getIsUnlocked, 1);
        long totalUnlocks = userAchievementMapper.selectCount(unlockedWrapper);

        LambdaQueryWrapper<UserAchievement> userWrapper = new LambdaQueryWrapper<>();
        userWrapper.select(UserAchievement::getUserId).groupBy(UserAchievement::getUserId);
        long uniqueUsers = userAchievementMapper.selectCount(userWrapper);

        LambdaQueryWrapper<UserAchievement> todayWrapper = new LambdaQueryWrapper<>();
        todayWrapper.eq(UserAchievement::getIsUnlocked, 1)
                .ge(UserAchievement::getUnlockedAt, LocalDateTime.now().toLocalDate().atStartOfDay());
        long todayUnlocks = userAchievementMapper.selectCount(todayWrapper);

        List<UserAchievement> allUnlocks = userAchievementMapper.selectList(unlockedWrapper);
        int totalRewardCoins = 0;
        for (UserAchievement ua : allUnlocks) {
            Achievement achievement = achievementMapper.selectById(ua.getAchievementId());
            if (achievement != null && achievement.getRewardCoins() != null) {
                totalRewardCoins += achievement.getRewardCoins();
            }
        }

        stats.put("totalAchievements", totalAchievements);
        stats.put("totalUnlocks", totalUnlocks);
        stats.put("uniqueUsers", uniqueUsers);
        stats.put("todayUnlocks", todayUnlocks);
        stats.put("totalRewardCoins", totalRewardCoins);
        return stats;
    }

    /** 家庭维度成就统计：只统计指定用户范围内的解锁数据 */
    public Map<String, Object> getFamilyAchievementStats(java.util.List<Long> userIds) {
        Map<String, Object> stats = new HashMap<>();
        LambdaQueryWrapper<Achievement> allWrapper = new LambdaQueryWrapper<>();
        allWrapper.eq(Achievement::getIsActive, 1);
        stats.put("totalAchievements", achievementMapper.selectCount(allWrapper));

        LambdaQueryWrapper<UserAchievement> unlockedWrapper = new LambdaQueryWrapper<>();
        unlockedWrapper.in(UserAchievement::getUserId, userIds).eq(UserAchievement::getIsUnlocked, 1);
        stats.put("totalUnlocks", userAchievementMapper.selectCount(unlockedWrapper));
        stats.put("totalRewardCoins", userAchievementMapper.selectList(unlockedWrapper).stream()
                .map(ua -> achievementMapper.selectById(ua.getAchievementId()))
                .filter(a -> a != null && a.getRewardCoins() != null)
                .mapToInt(a -> a.getRewardCoins()).sum());

        LambdaQueryWrapper<UserAchievement> userWrapper = new LambdaQueryWrapper<>();
        userWrapper.select(UserAchievement::getUserId).in(UserAchievement::getUserId, userIds).groupBy(UserAchievement::getUserId);
        stats.put("uniqueUsers", userAchievementMapper.selectCount(userWrapper));

        LambdaQueryWrapper<UserAchievement> todayWrapper = new LambdaQueryWrapper<>();
        todayWrapper.in(UserAchievement::getUserId, userIds).eq(UserAchievement::getIsUnlocked, 1)
                .ge(UserAchievement::getUnlockedAt, LocalDateTime.now().toLocalDate().atStartOfDay());
        stats.put("todayUnlocks", userAchievementMapper.selectCount(todayWrapper));
        return stats;
    }
}