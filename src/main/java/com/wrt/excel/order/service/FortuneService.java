package com.wrt.excel.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wrt.excel.order.config.FortuneProperties;
import com.wrt.excel.order.entity.Dish;
import com.wrt.excel.order.entity.FortuneDaily;
import com.wrt.excel.order.entity.User;
import com.wrt.excel.order.mapper.DishMapper;
import com.wrt.excel.order.mapper.FortuneDailyMapper;
import com.wrt.excel.order.mapper.UserMapper;
import com.wrt.excel.order.util.LoveZone;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

/**
 * 今日运势：每天免费揭晓一次；用尽后可用爱心币再摇（成功才扣币）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FortuneService {

    public static final String LEVEL_DAJI = "DAJI";
    public static final String LEVEL_XIAOJI = "XIAOJI";
    public static final String LEVEL_PING = "PING";
    public static final String LEVEL_XIAOXIN = "XIAOXIN";

    private final FortuneDailyMapper fortuneDailyMapper;
    private final DishMapper dishMapper;
    private final UserMapper userMapper;
    private final DislikeService dislikeService;
    private final CoinService coinService;
    private final FortuneProperties fortuneProperties;

    private static final Map<String, String> LEVEL_TITLE = Map.of(
            LEVEL_DAJI, "今日大吉",
            LEVEL_XIAOJI, "今日小吉",
            LEVEL_PING, "运势平平",
            LEVEL_XIAOXIN, "今日小心"
    );

    private static final Map<String, List<String>> COPY_POOL = Map.of(
            LEVEL_DAJI, List.of(
                    "今日大吉！适合点点宠自己的菜，布布先给你鼓鼓掌。",
                    "大吉气场满格～今天点单会特别顺，布布给你加好运 buff。",
                    "好运拉满！想吃啥就大胆点，布布站你这边。"
            ),
            LEVEL_XIAOJI, List.of(
                    "小吉气场在线，点单会更顺利一点点。",
                    "今天运气甜甜的，适合来一口暖心的。",
                    "小吉贴贴～布布觉得你会选到好吃的那道。"
            ),
            LEVEL_PING, List.of(
                    "运势平平没关系，好吃才是硬道理。",
                    "今天不赶不忙，稳稳点一顿就好。",
                    "平平淡淡也很好吃，布布陪你慢慢挑。"
            ),
            LEVEL_XIAOXIN, List.of(
                    "今天小心踩雷口味，要不先看看「今日口味」再点？",
                    "运势提醒：别冲动点太猎奇的，布布护着你。",
                    "小心为上～选个熟悉的安心菜，错不了。"
            )
    );

    public Map<String, Object> today(Long userId) {
        LocalDate date = LoveZone.today();
        FortuneDaily row = findToday(userId, date);
        return toView(userId, date, row, false, false);
    }

    /**
     * @param payExtra 今日已揭晓时须为 true，才会扣爱心币再摇；扣费仅在新结果落库成功后执行
     */
    @Transactional
    public Map<String, Object> reveal(Long userId, boolean payExtra) {
        LocalDate date = LoveZone.today();
        FortuneDaily existing = findToday(userId, date);
        int paidCost = Math.max(1, fortuneProperties.getPaidCost());

        if (existing != null && !payExtra) {
            return toView(userId, date, existing, false, false);
        }

        boolean needPay = existing != null;
        if (needPay) {
            int balance = safeBalance(userId);
            if (balance < paidCost) {
                throw new IllegalArgumentException("爱心币不够啦，再摇一次需要 " + paidCost
                        + " 币（当前 " + balance + "）");
            }
        }

        User user = userMapper.selectById(userId);
        String seed = buildSeed(userId, date) + (needPay ? "|pay|" + System.nanoTime() : "");
        Random rnd = new Random((seed.hashCode() * 31L) ^ System.nanoTime());

        String level = drawLevel(rnd);
        String title = LEVEL_TITLE.get(level);
        String copy = pickCopy(level, rnd);
        Dish dish = pickDish(userId, rnd);

        FortuneDaily row;
        if (needPay) {
            row = existing;
            row.setLevel(level);
            row.setTitle(title);
            row.setCopyText(copy);
            row.setSeed(seed.length() > 64 ? seed.substring(0, 64) : seed);
            row.setCreatedAt(LoveZone.now().withNano(0));
            if (dish != null) {
                row.setDishId(dish.getId());
                row.setDishName(dish.getName());
            } else {
                row.setDishId(null);
                row.setDishName(null);
            }
            fortuneDailyMapper.updateById(row);
            coinService.useCoins(userId, paidCost, "use_fortune", "运势再摇一次", row.getId());
            log.info("用户 {} 付费再摇运势 {} date={} cost={}", userId, level, date, paidCost);
            return toView(userId, date, row, true, true);
        }

        row = new FortuneDaily();
        row.setUserId(userId);
        row.setFamilyId(user != null ? user.getFamilyId() : null);
        row.setFortuneDate(date);
        row.setLevel(level);
        row.setTitle(title);
        row.setCopyText(copy);
        row.setSeed(seed.length() > 64 ? seed.substring(0, 64) : seed);
        row.setCreatedAt(LoveZone.now().withNano(0));
        if (dish != null) {
            row.setDishId(dish.getId());
            row.setDishName(dish.getName());
        }

        try {
            fortuneDailyMapper.insert(row);
        } catch (DuplicateKeyException e) {
            FortuneDaily raced = findToday(userId, date);
            if (raced != null) {
                return toView(userId, date, raced, false, false);
            }
            throw e;
        }

        log.info("用户 {} 揭晓运势 {} date={}", userId, level, date);
        return toView(userId, date, row, true, false);
    }

    private FortuneDaily findToday(Long userId, LocalDate date) {
        return fortuneDailyMapper.selectOne(new LambdaQueryWrapper<FortuneDaily>()
                .eq(FortuneDaily::getUserId, userId)
                .eq(FortuneDaily::getFortuneDate, date)
                .last("LIMIT 1"));
    }

    private Map<String, Object> toView(Long userId, LocalDate date, FortuneDaily row,
                                       boolean justRevealed, boolean paid) {
        int paidCost = Math.max(1, fortuneProperties.getPaidCost());
        int balance = safeBalance(userId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("date", date.toString());
        data.put("revealed", row != null);
        data.put("justRevealed", justRevealed);
        data.put("paid", paid);
        data.put("cost", paid ? paidCost : 0);
        data.put("paidCost", paidCost);
        data.put("coinBalance", balance);
        data.put("free", row == null);
        data.put("canPay", row != null && balance >= paidCost);
        if (row == null) {
            data.put("message", "布布闭上眼摇一摇～揭开你的今日运势吧（每天免费 1 次）");
            return data;
        }
        data.put("level", row.getLevel());
        data.put("levelLabel", LEVEL_TITLE.getOrDefault(row.getLevel(), row.getTitle()));
        data.put("title", row.getTitle());
        data.put("copyText", row.getCopyText());
        data.put("message", paid
                ? ("再摇成功～花了 " + paidCost + " 爱心币（余额 " + balance + "）")
                : ("今天免费运势已揭晓。想再摇一次可花 " + paidCost + " 爱心币（余额 " + balance + "）"));
        data.put("dish", dishBrief(row.getDishId(), row.getDishName()));
        data.put("createdAt", row.getCreatedAt());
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

    private Map<String, Object> dishBrief(Long dishId, String fallbackName) {
        if (dishId == null) {
            return null;
        }
        Dish dish = dishMapper.selectById(dishId);
        Map<String, Object> m = new LinkedHashMap<>();
        if (dish == null) {
            m.put("id", dishId);
            m.put("name", fallbackName);
            m.put("soldOut", true);
            return m;
        }
        m.put("id", dish.getId());
        m.put("name", dish.getName());
        m.put("description", dish.getDescription());
        m.put("imageUrl", dish.getImageUrl());
        m.put("price", dish.getPrice());
        m.put("priceType", dish.getPriceType() != null ? dish.getPriceType() : "爱心币");
        m.put("soldOut", dish.getIsSoldOut() != null && dish.getIsSoldOut() == 1);
        m.put("badge", "运势推荐");
        return m;
    }

    /** 大吉 15% / 小吉 40% / 平平 35% / 小心 10% */
    private String drawLevel(Random rnd) {
        int roll = rnd.nextInt(100);
        if (roll < 15) return LEVEL_DAJI;
        if (roll < 55) return LEVEL_XIAOJI;
        if (roll < 90) return LEVEL_PING;
        return LEVEL_XIAOXIN;
    }

    private String pickCopy(String level, Random rnd) {
        List<String> pool = COPY_POOL.getOrDefault(level, COPY_POOL.get(LEVEL_PING));
        return pool.get(rnd.nextInt(pool.size()));
    }

    private Dish pickDish(Long userId, Random rnd) {
        // 菜品推荐是锦上添花：任何查询失败都不能阻断日签揭晓
        try {
            List<Long> dislikeIds = dislikeService.getUserDislikeDishIds(userId);
            List<Dish> all = dishMapper.selectList(new LambdaQueryWrapper<Dish>()
                    .eq(Dish::getIsSoldOut, 0));
            if (all == null || all.isEmpty()) {
                return null;
            }
            List<Dish> available = all.stream()
                    .filter(d -> d != null && d.getId() != null)
                    .filter(d -> dislikeIds == null || !dislikeIds.contains(d.getId()))
                    .collect(Collectors.toCollection(ArrayList::new));
            if (available.isEmpty()) {
                return null;
            }
            return available.get(rnd.nextInt(available.size()));
        } catch (Exception e) {
            log.warn("运势选菜失败（忽略，仍揭晓）userId={}: {}", userId, e.getMessage());
            return null;
        }
    }

    private static String buildSeed(Long userId, LocalDate date) {
        String raw = userId + "|" + date;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(dig).substring(0, 16);
        } catch (Exception e) {
            return Integer.toHexString(raw.hashCode());
        }
    }
}
