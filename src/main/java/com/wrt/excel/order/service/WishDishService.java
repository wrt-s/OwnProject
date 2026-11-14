package com.wrt.excel.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wrt.excel.order.dto.CartItemDTO;
import com.wrt.excel.order.dto.OrderRequestDTO;
import com.wrt.excel.order.entity.Dish;
import com.wrt.excel.order.entity.Order;
import com.wrt.excel.order.entity.User;
import com.wrt.excel.order.entity.WishDish;
import com.wrt.excel.order.mapper.DishMapper;
import com.wrt.excel.order.mapper.UserMapper;
import com.wrt.excel.order.mapper.WishDishMapper;
import com.wrt.excel.order.util.LoveZone;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 许愿菜：一方许愿，布布（CHEF）接单。
 * 许愿本身不扣币。若许愿的是菜单里的菜，接单时走现有 OrderService 按原价生成待处理订单，
 * 爱心币按原有下单规则从许愿人余额扣除；余额不足则接单失败、不改状态、不扣费。
 * 自定义菜名（菜单没有）只改状态，不造菜价、不自动下单。
 */
@Slf4j
@Service
public class WishDishService {

    @Autowired
    private WishDishMapper wishDishMapper;

    @Autowired
    private DishMapper dishMapper;

    @Autowired
    private UserMapper userMapper;

    @Autowired
    private OrderService orderService;

    @Autowired
    private CoinService coinService;

    @Autowired
    private AppNotifyService appNotifyService;

    public WishDish createWish(Long userId, Long familyId, Long dishId, String dishName, String remark) {
        if (userId == null) {
            throw new IllegalArgumentException("用户未登录");
        }
        String name = dishName == null ? "" : dishName.trim();
        Dish dish = null;
        if (dishId != null) {
            dish = dishMapper.selectById(dishId);
            if (dish == null) {
                throw new IllegalArgumentException("菜品不存在");
            }
            name = dish.getName();
        }
        if (name.isEmpty()) {
            throw new IllegalArgumentException("请选择菜品或填写想吃的菜名");
        }
        if (name.length() > 64) {
            name = name.substring(0, 64);
        }
        String note = remark == null ? null : remark.trim();
        if (note != null && note.length() > 200) {
            note = note.substring(0, 200);
        }

        WishDish wish = new WishDish();
        wish.setFamilyId(familyId != null ? familyId : AuthService.DEFAULT_FAMILY_ID);
        wish.setUserId(userId);
        wish.setDishId(dish == null ? null : dish.getId());
        wish.setDishName(name);
        wish.setRemark(note == null || note.isEmpty() ? null : note);
        wish.setStatus(WishDish.STATUS_PENDING);
        wish.setCreatedAt(LoveZone.now());
        wish.setUpdatedAt(LoveZone.now());
        wishDishMapper.insert(wish);
        decorate(wish);

        User wisher = userMapper.selectById(userId);
        String wisherName = displayName(wisher);
        notifyFamilyChefs(wish.getFamilyId(), userId,
                "新的许愿菜",
                wisherName + " 许愿了「" + name + "」",
                wish.getId());
        return wish;
    }

    public List<WishDish> listMine(Long userId) {
        List<WishDish> list = wishDishMapper.selectList(new LambdaQueryWrapper<WishDish>()
                .eq(WishDish::getUserId, userId)
                .orderByDesc(WishDish::getCreatedAt)
                .last("LIMIT 50"));
        list.forEach(this::decorate);
        return list;
    }

    public List<WishDish> listFamily(Long familyId) {
        Long fid = familyId != null ? familyId : AuthService.DEFAULT_FAMILY_ID;
        List<WishDish> list = wishDishMapper.selectList(new LambdaQueryWrapper<WishDish>()
                .eq(WishDish::getFamilyId, fid)
                .orderByDesc(WishDish::getCreatedAt)
                .last("LIMIT 80"));
        list.forEach(this::decorate);
        return list;
    }

    public WishDish cancel(Long userId, Long wishId) {
        WishDish wish = requireWish(wishId);
        if (!userId.equals(wish.getUserId())) {
            throw new IllegalStateException("只能取消自己的许愿");
        }
        if (!WishDish.STATUS_PENDING.equals(wish.getStatus())) {
            throw new IllegalArgumentException("只能取消待接单的许愿");
        }
        wish.setStatus(WishDish.STATUS_CANCELLED);
        wish.setUpdatedAt(LoveZone.now());
        wishDishMapper.updateById(wish);
        decorate(wish);
        notifyFamilyChefs(wish.getFamilyId(), userId,
                "许愿已取消",
                displayName(userMapper.selectById(userId)) + " 取消了「" + wish.getDishName() + "」",
                wish.getId());
        return wish;
    }

    /**
     * 厨师接单。菜单菜：走 OrderService.createOrder（数量 1、原价，备注标明来自许愿）。
     * 自定义菜：只改状态，不扣费、不造菜价。
     */
    @Transactional(rollbackFor = Exception.class)
    public WishDish accept(Long chefUserId, Long wishId) {
        WishDish wish = requireWish(wishId);
        if (!WishDish.STATUS_PENDING.equals(wish.getStatus())) {
            throw new IllegalArgumentException("该许愿不是待接单状态");
        }
        User chef = userMapper.selectById(chefUserId);
        assertChefSameFamily(chef, wish);

        if (wish.getDishId() != null) {
            Dish dish = dishMapper.selectById(wish.getDishId());
            if (dish == null) {
                throw new IllegalArgumentException("菜单里已找不到这道菜，无法自动下单。可拒绝此许愿后让对方改用自定义菜名");
            }
            if (dish.getIsSoldOut() != null && dish.getIsSoldOut() == 1) {
                throw new IllegalArgumentException("「" + dish.getName() + "」已售罄，暂时无法接单下单");
            }
            int unit = dish.getPrice() == null ? 0 : dish.getPrice();
            String pt = OrderService.normalizePriceType(dish.getPriceType());
            if (OrderService.isLoveCoin(pt) && unit > 0) {
                Integer balance = coinService.getBalance(wish.getUserId());
                int bal = balance == null ? 0 : balance;
                if (bal < unit) {
                    throw new IllegalArgumentException(
                            "许愿人爱心币不足，接单失败（余额 " + bal + "，需要 " + unit + "），未扣费、许愿仍待接单");
                }
            }
            try {
                OrderRequestDTO req = new OrderRequestDTO();
                req.setUserId(wish.getUserId());
                CartItemDTO item = new CartItemDTO();
                item.setDishId(dish.getId());
                item.setQuantity(1);
                item.setRemark("来自许愿菜");
                req.setItems(List.of(item));
                String remark = "来自许愿菜 #" + wish.getId() + "「" + wish.getDishName() + "」";
                if (wish.getRemark() != null && !wish.getRemark().isBlank()) {
                    remark = remark + "；许愿备注：" + wish.getRemark();
                }
                req.setRemark(remark);
                Order order = orderService.createOrder(req);
                wish.setOrderId(order.getId());
            } catch (IllegalArgumentException | IllegalStateException e) {
                String msg = e.getMessage() == null ? "下单失败" : e.getMessage();
                if (msg.contains("爱心币余额不足") || msg.contains("余额不足")) {
                    throw new IllegalArgumentException(
                            "许愿人爱心币不足，接单失败，未扣费、许愿仍待接单（" + msg + "）");
                }
                throw new IllegalArgumentException("自动生成订单失败，未接单：" + msg);
            }
        }

        wish.setStatus(WishDish.STATUS_ACCEPTED);
        wish.setAcceptedBy(chefUserId);
        wish.setAcceptedAt(LoveZone.now());
        wish.setUpdatedAt(LoveZone.now());
        wishDishMapper.updateById(wish);
        decorate(wish);

        String body;
        if (wish.getOrderId() != null) {
            body = "布布已接单「" + wish.getDishName() + "」，已按原价生成待处理订单";
        } else {
            body = "布布已接单「" + wish.getDishName() + "」（自定义菜，未自动下单），会再和你沟通或手动做";
        }
        appNotifyService.notifyWish(wish.getUserId(), "许愿已接单", body, String.valueOf(wish.getId()));
        return wish;
    }

    public WishDish reject(Long chefUserId, Long wishId, String reason) {
        WishDish wish = requireWish(wishId);
        if (!WishDish.STATUS_PENDING.equals(wish.getStatus())) {
            throw new IllegalArgumentException("只能拒绝待接单的许愿");
        }
        User chef = userMapper.selectById(chefUserId);
        assertChefSameFamily(chef, wish);
        String note = reason == null ? "" : reason.trim();
        if (note.length() > 200) {
            note = note.substring(0, 200);
        }
        wish.setStatus(WishDish.STATUS_REJECTED);
        wish.setAcceptedBy(chefUserId);
        wish.setCloseReason(note.isEmpty() ? null : note);
        wish.setUpdatedAt(LoveZone.now());
        wishDishMapper.updateById(wish);
        decorate(wish);
        String body = "布布拒绝了「" + wish.getDishName() + "」" + (note.isEmpty() ? "" : ("：" + note));
        appNotifyService.notifyWish(wish.getUserId(), "许愿未接单", body, String.valueOf(wish.getId()));
        return wish;
    }

    public WishDish complete(Long chefUserId, Long wishId) {
        WishDish wish = requireWish(wishId);
        if (!WishDish.STATUS_ACCEPTED.equals(wish.getStatus())) {
            throw new IllegalArgumentException("只能完成已接单的许愿");
        }
        User chef = userMapper.selectById(chefUserId);
        assertChefSameFamily(chef, wish);
        wish.setStatus(WishDish.STATUS_COMPLETED);
        wish.setUpdatedAt(LoveZone.now());
        wishDishMapper.updateById(wish);
        decorate(wish);
        appNotifyService.notifyWish(wish.getUserId(), "许愿已完成",
                "「" + wish.getDishName() + "」已经做好啦", String.valueOf(wish.getId()));
        return wish;
    }


    private void assertChefSameFamily(User chef, WishDish wish) {
        if (chef == null || !chef.isChef()) {
            throw new IllegalStateException("只有做餐方可以操作");
        }
        Long chefFid = chef.getFamilyId() != null ? chef.getFamilyId() : AuthService.DEFAULT_FAMILY_ID;
        Long wishFid = wish.getFamilyId() != null ? wish.getFamilyId() : AuthService.DEFAULT_FAMILY_ID;
        if (!chefFid.equals(wishFid)) {
            throw new IllegalStateException("无权操作此家庭的许愿");
        }
    }

    private WishDish requireWish(Long wishId) {
        if (wishId == null) {
            throw new IllegalArgumentException("缺少许愿 ID");
        }
        WishDish wish = wishDishMapper.selectById(wishId);
        if (wish == null) {
            throw new IllegalArgumentException("许愿不存在");
        }
        return wish;
    }

    private void decorate(WishDish wish) {
        if (wish == null) return;
        User u = wish.getUserId() == null ? null : userMapper.selectById(wish.getUserId());
        wish.setUserNickname(displayName(u));
        if (wish.getAcceptedBy() != null) {
            wish.setAcceptedByNickname(displayName(userMapper.selectById(wish.getAcceptedBy())));
        }
        wish.setStatusLabel(statusLabel(wish.getStatus()));
    }

    private void notifyFamilyChefs(Long familyId, Long excludeUserId, String title, String body, Long wishId) {
        Long fid = familyId != null ? familyId : AuthService.DEFAULT_FAMILY_ID;
        List<User> list = userMapper.selectList(new LambdaQueryWrapper<User>()
                .eq(User::getFamilyId, fid));
        if (list == null) return;
        for (User u : list) {
            if (u == null || u.getId() == null || !u.isChef()) continue;
            if (excludeUserId != null && excludeUserId.equals(u.getId())) continue;
            appNotifyService.notifyWish(u.getId(), title, body, String.valueOf(wishId));
        }
    }

    private static String displayName(User u) {
        if (u == null) return "家人";
        if (u.getNickname() != null && !u.getNickname().isBlank()) {
            return u.getNickname().trim();
        }
        return u.isChef() ? "布布" : "点单方";
    }

    public static String statusLabel(String status) {
        if (status == null) return "";
        return switch (status) {
            case WishDish.STATUS_PENDING -> "待接单";
            case WishDish.STATUS_ACCEPTED -> "已接单";
            case WishDish.STATUS_COMPLETED -> "已完成";
            case WishDish.STATUS_CANCELLED -> "已取消";
            case WishDish.STATUS_REJECTED -> "已拒绝";
            default -> status;
        };
    }
}
