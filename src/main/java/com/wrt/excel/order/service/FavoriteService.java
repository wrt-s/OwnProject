package com.wrt.excel.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wrt.excel.order.entity.Category;
import com.wrt.excel.order.entity.Dish;
import com.wrt.excel.order.entity.DishFavorite;
import com.wrt.excel.order.mapper.CategoryMapper;
import com.wrt.excel.order.mapper.DishFavoriteMapper;
import com.wrt.excel.order.mapper.DishMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 收藏服务
 */
@Slf4j
@Service
public class FavoriteService {
    
    @Autowired
    private DishFavoriteMapper dishFavoriteMapper;
    
    @Autowired
    private DishMapper dishMapper;

    @Autowired
    private CategoryMapper categoryMapper;

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    
    /**
     * 添加收藏
     */
    @Transactional
    public void addFavorite(Long userId, Long familyId, Long dishId) {
        if (familyId == null) familyId = 1L;
        LambdaQueryWrapper<DishFavorite> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DishFavorite::getFamilyId, familyId)
               .eq(DishFavorite::getDishId, dishId);
        if (dishFavoriteMapper.selectCount(wrapper) > 0) {
            throw new IllegalStateException("已经收藏过该菜品");
        }
        Dish dish = dishMapper.selectById(dishId);
        if (dish == null) {
            throw new IllegalArgumentException("菜品不存在");
        }
        DishFavorite favorite = new DishFavorite();
        favorite.setUserId(userId);
        favorite.setFamilyId(familyId);
        favorite.setDishId(dishId);
        favorite.setCreatedAt(LocalDateTime.now(ZONE));
        dishFavoriteMapper.insert(favorite);
        log.info("家庭 {} 用户 {} 收藏菜品 {}", familyId, userId, dishId);
    }
    
    /**
     * 取消收藏
     */
    @Transactional
    public void removeFavorite(Long userId, Long familyId, Long dishId) {
        if (familyId == null) familyId = 1L;
        LambdaQueryWrapper<DishFavorite> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DishFavorite::getFamilyId, familyId)
               .eq(DishFavorite::getDishId, dishId);
        dishFavoriteMapper.delete(wrapper);
        log.info("家庭 {} 用户 {} 取消收藏菜品 {}", familyId, userId, dishId);
    }
    
    /**
     * 获取用户收藏列表（包含菜品信息），默认按收藏时间降序；无收藏时间的排在后面。
     */
    public List<Dish> getUserFavorites(Long familyId) {
        return listFavoriteRows(familyId, null, null, null).stream()
                .map(row -> (Dish) row.get("dish"))
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    /**
     * 收藏列表（带收藏时间与菜品），可按关键词、分类、价格类型筛选；排序仍为收藏时间降序。
     */
    public List<Map<String, Object>> listFavoriteRows(Long familyId, String keyword, Long categoryId, String priceType) {
        if (familyId == null) familyId = 1L;
        LambdaQueryWrapper<DishFavorite> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DishFavorite::getFamilyId, familyId);
        List<DishFavorite> favorites = dishFavoriteMapper.selectList(wrapper);
        favorites.sort(Comparator
                .comparing(DishFavorite::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(DishFavorite::getId, Comparator.nullsLast(Comparator.reverseOrder())));
        if (favorites.isEmpty()) {
            return List.of();
        }
        List<Long> dishIds = favorites.stream()
                .map(DishFavorite::getDishId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        Map<Long, Dish> dishMap = dishIds.isEmpty() ? Map.of() : dishMapper.selectBatchIds(dishIds).stream()
                .filter(Objects::nonNull)
                .collect(Collectors.toMap(Dish::getId, d -> d, (a, b) -> a));
        Map<Long, String> categoryNames = new HashMap<>();
        List<Category> categories = categoryMapper.selectList(null);
        if (categories != null) {
            for (Category c : categories) {
                if (c != null && c.getId() != null) {
                    categoryNames.put(c.getId(), c.getName());
                }
            }
        }
        String kw = keyword == null ? "" : keyword.trim().toLowerCase();
        String price = priceType == null ? "" : priceType.trim();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (DishFavorite fav : favorites) {
            Dish dish = fav.getDishId() == null ? null : dishMap.get(fav.getDishId());
            if (dish == null) {
                continue;
            }
            if (categoryId != null && !categoryId.equals(dish.getCategoryId())) {
                continue;
            }
            if (!price.isEmpty() && !price.equals(dish.getPriceType() == null ? "" : dish.getPriceType().trim())) {
                continue;
            }
            if (!kw.isEmpty()) {
                String blob = ((dish.getName() == null ? "" : dish.getName()) + " "
                        + (dish.getDescription() == null ? "" : dish.getDescription()) + " "
                        + (dish.getTags() == null ? "" : dish.getTags()) + " "
                        + (dish.getPriceType() == null ? "" : dish.getPriceType()) + " "
                        + categoryNames.getOrDefault(dish.getCategoryId(), "")).toLowerCase();
                if (!blob.contains(kw)) {
                    continue;
                }
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", fav.getId());
            row.put("favoriteId", fav.getId());
            row.put("dishId", fav.getDishId());
            row.put("createdAt", fav.getCreatedAt());
            row.put("favoritedAt", fav.getCreatedAt());
            row.put("categoryName", categoryNames.get(dish.getCategoryId()));
            row.put("dish", dish);
            rows.add(row);
        }
        return rows;
    }
    
    /**
     * 检查是否已收藏
     */
    public boolean isFavorited(Long familyId, Long dishId) {
        if (familyId == null) familyId = 1L;
        LambdaQueryWrapper<DishFavorite> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DishFavorite::getFamilyId, familyId)
               .eq(DishFavorite::getDishId, dishId);
        return dishFavoriteMapper.selectCount(wrapper) > 0;
    }
    
    /**
     * 获取全局收藏统计（用于后台管理）
     * @return 全局统计信息
     */
    public Map<String, Object> getGlobalFavoriteStats() {
        Map<String, Object> stats = new HashMap<>();
        
        // 总收藏次数
        long totalFavorites = dishFavoriteMapper.selectCount(null);
        
        // 参与收藏的用户数
        LambdaQueryWrapper<DishFavorite> userWrapper = new LambdaQueryWrapper<>();
        userWrapper.select(DishFavorite::getUserId)
                   .groupBy(DishFavorite::getUserId);
        long uniqueUsers = dishFavoriteMapper.selectCount(userWrapper);
        
        // 被收藏的菜品数
        LambdaQueryWrapper<DishFavorite> dishWrapper = new LambdaQueryWrapper<>();
        dishWrapper.select(DishFavorite::getDishId)
                   .groupBy(DishFavorite::getDishId);
        long uniqueDishes = dishFavoriteMapper.selectCount(dishWrapper);
        
        // 今日新增收藏
        LambdaQueryWrapper<DishFavorite> todayWrapper = new LambdaQueryWrapper<>();
        todayWrapper.ge(DishFavorite::getCreatedAt, java.time.LocalDate.now().atStartOfDay());
        long todayFavorites = dishFavoriteMapper.selectCount(todayWrapper);
        
        stats.put("totalFavorites", totalFavorites);
        stats.put("uniqueUsers", uniqueUsers);
        stats.put("uniqueDishes", uniqueDishes);
        stats.put("todayFavorites", todayFavorites);

        return stats;
    }

    /** 家庭维度收藏统计：只统计指定用户范围内的收藏数据 */
    public Map<String, Object> getFamilyFavoriteStats(java.util.List<Long> userIds) {
        Map<String, Object> stats = new HashMap<>();

        stats.put("totalFavorites", dishFavoriteMapper.selectCount(
                new LambdaQueryWrapper<DishFavorite>().in(DishFavorite::getUserId, userIds)));

        LambdaQueryWrapper<DishFavorite> userWrapper = new LambdaQueryWrapper<>();
        userWrapper.select(DishFavorite::getUserId).in(DishFavorite::getUserId, userIds).groupBy(DishFavorite::getUserId);
        stats.put("uniqueUsers", dishFavoriteMapper.selectCount(userWrapper));

        LambdaQueryWrapper<DishFavorite> dishWrapper = new LambdaQueryWrapper<>();
        dishWrapper.select(DishFavorite::getDishId).in(DishFavorite::getUserId, userIds).groupBy(DishFavorite::getDishId);
        stats.put("uniqueDishes", dishFavoriteMapper.selectCount(dishWrapper));

        stats.put("todayFavorites", dishFavoriteMapper.selectCount(
                new LambdaQueryWrapper<DishFavorite>().in(DishFavorite::getUserId, userIds)
                        .ge(DishFavorite::getCreatedAt, java.time.LocalDate.now().atStartOfDay())));

        return stats;
    }
}
