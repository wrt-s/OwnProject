package com.wrt.excel.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.wrt.excel.order.entity.Family;
import com.wrt.excel.order.entity.User;
import com.wrt.excel.order.mapper.FamilyMapper;
import com.wrt.excel.order.mapper.UserMapper;
import com.wrt.excel.system.service.FileUploadService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 家庭管理：创建 / 加入 / 成员列表 / 邀请码 / 退出。
 * 成员归属以 user.family_id 为准，family 表只存元信息。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FamilyService {

    private final FamilyMapper familyMapper;
    private final UserMapper userMapper;
    private final FileUploadService fileUploadService;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // 去掉易混淆的 I/O/0/1

    /** 单个家庭最多成员数（点单方 + 做餐方，再多就是串门了） */
    public static final int MAX_MEMBERS = 3;

    /** 生成一个不重复的邀请码 */
    public String generateUniqueInviteCode() {
        for (int attempt = 0; attempt < 20; attempt++) {
            StringBuilder sb = new StringBuilder(8);
            for (int i = 0; i < 8; i++) {
                sb.append(CODE_CHARS.charAt(RANDOM.nextInt(CODE_CHARS.length())));
            }
            String code = sb.toString();
            Long count = familyMapper.selectCount(new LambdaQueryWrapper<Family>()
                    .eq(Family::getInviteCode, code));
            if (count == null || count == 0) return code;
        }
        // 兜底：几乎不可能走到
        return "LOVE" + System.currentTimeMillis() % 100000000L;
    }

    /**
     * 创建家庭并把用户设为成员（点单方 ORDERER）。
     */
    @Transactional
    public Family createFamily(User owner, String familyName) {
        String code = generateUniqueInviteCode();
        Family family = new Family();
        family.setName(StringUtils.hasText(familyName) ? familyName.trim() : "我们的小家");
        family.setInviteCode(code);
        family.setOwnerId(owner.getId());
        familyMapper.insert(family);

        owner.setFamilyId(family.getId());
        owner.setRole(User.ROLE_ORDERER);
        userMapper.updateById(owner);
        return family;
    }

    /**
     * 凭邀请码加入家庭（做餐方 CHEF）。返回家庭，找不到抛异常。
     * 家庭最多 {@link #MAX_MEMBERS} 人：这里对 family 行加排他锁再数人数，
     * 避免两个人同时用同一邀请码、各自读到「还差一个名额」后一起写进来。
     */
    @Transactional
    public Family joinFamily(User user, String inviteCode) {
        if (!StringUtils.hasText(inviteCode)) {
            throw new IllegalArgumentException("请输入邀请码");
        }
        Family family = familyMapper.selectOne(new LambdaQueryWrapper<Family>()
                .eq(Family::getInviteCode, inviteCode.trim().toUpperCase())
                .last("LIMIT 1 FOR UPDATE"));
        if (family == null) {
            throw new IllegalArgumentException("邀请码无效，请核对后重试");
        }
        // 已经是目标家庭成员：幂等返回，重复点「加入」不再占名额
        if (family.getId() != null && family.getId().equals(user.getFamilyId())) {
            return family;
        }
        // 成员数必须用当前读（FOR UPDATE），不能用快照读：
        // 注册事务在更早的「手机号是否已存在」查询时已建立 read view，
        // 若此时用普通 SELECT 数人数，会看不到别人刚提交的新成员，导致并发突破上限。
        List<User> members = userMapper.selectList(new LambdaQueryWrapper<User>()
                .select(User::getId)
                .eq(User::getFamilyId, family.getId())
                .last("FOR UPDATE"));
        long current = members == null ? 0L : members.size();
        if (current >= MAX_MEMBERS) {
            throw new IllegalArgumentException("这个家庭已经有 " + current + " 位成员啦，最多只能 " + MAX_MEMBERS + " 人");
        }
        user.setFamilyId(family.getId());
        user.setRole(User.ROLE_CHEF);
        userMapper.updateById(user);
        log.info("用户 {} 加入家庭 {}，当前成员数 {}/{}", user.getId(), family.getId(), current + 1, MAX_MEMBERS);
        return family;
    }

    /** 家庭不存在时按需补建（兼容尚无 family 记录的老家庭） */
    public Family familyOf(Long familyId) {
        if (familyId == null) return null;
        Family f = familyMapper.selectById(familyId);
        if (f == null) {
            // 兜底建一条，避免邀请码功能对老家庭不可用
            f = new Family();
            f.setId(familyId);
            f.setName("我们的小家");
            f.setInviteCode(generateUniqueInviteCode());
            try {
                familyMapper.insert(f);
            } catch (Exception ignore) {
                f = familyMapper.selectById(familyId);
            }
        }
        return f;
    }

    /** 查询家庭成员 */
    public List<Map<String, Object>> members(Long familyId) {
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .eq(User::getFamilyId, familyId)
                .orderByAsc(User::getId));
        List<Map<String, Object>> list = new ArrayList<>();
        if (users == null) return list;
        for (User u : users) {
            Map<String, Object> m = new HashMap<>();
            m.put("id", u.getId());
            m.put("nickname", u.getNickname());
            m.put("role", u.normalizedRole());
            m.put("roleLabel", u.isChef() ? "做餐方" : "点单方");
            m.put("avatarUrl", readableAvatar(u.getAvatarUrl()));
            list.add(m);
        }
        return list;
    }

    private String readableAvatar(String stored) {
        if (stored == null || stored.isBlank() || fileUploadService == null) return stored;
        try {
            return fileUploadService.toReadableUrl(stored);
        } catch (Exception e) {
            return stored;
        }
    }

    /** 刷新邀请码（仅创建者可操作） */
    @Transactional
    public String refreshInviteCode(User user) {
        Family family = familyMapper.selectById(user.getFamilyId());
        if (family == null) {
            throw new IllegalStateException("家庭不存在");
        }
        if (!java.util.Objects.equals(family.getOwnerId(), user.getId())) {
            throw new IllegalStateException("仅家庭创建者可刷新邀请码");
        }
        String code = generateUniqueInviteCode();
        family.setInviteCode(code);
        familyMapper.updateById(family);
        return code;
    }

    /** 重命名家庭（仅创建者） */
    @Transactional
    public void renameFamily(User user, String name) {
        if (!StringUtils.hasText(name) || name.trim().length() > 50) {
            throw new IllegalArgumentException("家庭名称需为 1～50 个字符");
        }
        Family family = familyMapper.selectById(user.getFamilyId());
        if (family == null) {
            throw new IllegalStateException("家庭不存在");
        }
        if (!java.util.Objects.equals(family.getOwnerId(), user.getId())) {
            throw new IllegalStateException("仅家庭创建者可修改家庭名称");
        }
        family.setName(name.trim());
        familyMapper.updateById(family);
    }

    /**
     * 退出家庭：为当前用户新建一个独立家庭（只有自己），避免回到默认家庭串数据。
     * 若家庭里还有其他成员，原家庭保留给对方。
     */
    @Transactional
    public Family leaveFamily(User user) {
        String code = generateUniqueInviteCode();
        Family solo = new Family();
        solo.setName("我的小家");
        solo.setInviteCode(code);
        solo.setOwnerId(user.getId());
        familyMapper.insert(solo);

        user.setFamilyId(solo.getId());
        user.setRole(User.ROLE_ORDERER);
        userMapper.updateById(user);
        return solo;
    }
}
