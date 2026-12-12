package com.wrt.excel.order.controller;

import com.wrt.excel.order.entity.Family;
import com.wrt.excel.order.entity.User;
import com.wrt.excel.order.service.AuthService;
import com.wrt.excel.order.service.FamilyService;
import jakarta.servlet.http.HttpSession;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * 家庭管理：查看家庭与成员、创建/加入家庭、邀请码、退出。
 * 成员身份一律以 Session 为准，不信任客户端 userId。
 */
@Slf4j
@RestController
@RequestMapping("/api/family")
@RequiredArgsConstructor
public class FamilyController {

    private final AuthService authService;
    private final FamilyService familyService;

    /** 当前家庭信息 + 成员列表 */
    @GetMapping("/info")
    public Map<String, Object> info(HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        User user = authService.currentUser(session);
        if (user == null) {
            result.put("code", 401);
            result.put("message", "未登录");
            return result;
        }
        Long familyId = user.getFamilyId() != null ? user.getFamilyId() : AuthService.DEFAULT_FAMILY_ID;
        Family family = familyService.familyOf(familyId);
        Map<String, Object> data = new HashMap<>();
        data.put("familyId", familyId);
        data.put("name", family != null ? family.getName() : "我们的小家");
        data.put("inviteCode", family != null ? family.getInviteCode() : "");
        data.put("ownerId", family != null ? family.getOwnerId() : null);
        data.put("isOwner", family != null && java.util.Objects.equals(family.getOwnerId(), user.getId()));
        data.put("role", user.normalizedRole());
        data.put("maxMembers", FamilyService.MAX_MEMBERS);
        data.put("members", familyService.members(familyId));
        result.put("code", 200);
        result.put("message", "success");
        result.put("data", data);
        return result;
    }

    /** 已登录用户创建新家庭（从原家庭迁出） */
    @PostMapping("/create")
    public Map<String, Object> create(@RequestBody(required = false) NameRequest req, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            User user = requireUser(session);
            String name = req == null ? null : req.getName();
            Family family = familyService.createFamily(user, name);
            authService.bindSession(user, session);
            result.put("code", 200);
            result.put("message", "家庭已创建");
            result.put("data", simpleFamily(family, user));
        } catch (IllegalStateException | IllegalArgumentException e) {
            fail(result, e.getMessage());
        } catch (Exception e) {
            log.error("创建家庭失败", e);
            fail(result, "创建失败，请稍后重试");
        }
        return result;
    }

    /** 已登录用户凭邀请码加入家庭 */
    @PostMapping("/join")
    public Map<String, Object> join(@RequestBody InviteRequest req, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            User user = requireUser(session);
            String code = req == null ? null : req.getInviteCode();
            Family family = familyService.joinFamily(user, code);
            authService.bindSession(user, session);
            result.put("code", 200);
            result.put("message", "已加入家庭");
            result.put("data", simpleFamily(family, user));
        } catch (IllegalStateException | IllegalArgumentException e) {
            fail(result, e.getMessage());
        } catch (Exception e) {
            log.error("加入家庭失败", e);
            fail(result, "加入失败，请稍后重试");
        }
        return result;
    }

    /** 刷新邀请码（仅创建者） */
    @PostMapping("/invite-code/refresh")
    public Map<String, Object> refreshInviteCode(HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            User user = requireUser(session);
            String code = familyService.refreshInviteCode(user);
            result.put("code", 200);
            result.put("message", "邀请码已刷新");
            result.put("data", java.util.Collections.singletonMap("inviteCode", code));
        } catch (IllegalStateException | IllegalArgumentException e) {
            fail(result, e.getMessage());
        } catch (Exception e) {
            log.error("刷新邀请码失败", e);
            fail(result, "刷新失败，请稍后重试");
        }
        return result;
    }

    /** 重命名家庭（仅创建者） */
    @PostMapping("/rename")
    public Map<String, Object> rename(@RequestBody(required = false) NameRequest req, HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            User user = requireUser(session);
            familyService.renameFamily(user, req == null ? null : req.getName());
            result.put("code", 200);
            result.put("message", "家庭名称已更新");
        } catch (IllegalStateException | IllegalArgumentException e) {
            fail(result, e.getMessage());
        } catch (Exception e) {
            log.error("重命名家庭失败", e);
            fail(result, "修改失败，请稍后重试");
        }
        return result;
    }

    /** 退出家庭：新建独立家庭，避免数据串到默认家庭 */
    @PostMapping("/leave")
    public Map<String, Object> leave(HttpSession session) {
        Map<String, Object> result = new HashMap<>();
        try {
            User user = requireUser(session);
            familyService.leaveFamily(user);
            bindRole(session, user);
            result.put("code", 200);
            result.put("message", "已退出家庭");
            result.put("data", authService.toPublicProfile(user));
        } catch (IllegalStateException | IllegalArgumentException e) {
            fail(result, e.getMessage());
        } catch (Exception e) {
            log.error("退出家庭失败", e);
            fail(result, "退出失败，请稍后重试");
        }
        return result;
    }

    private User requireUser(HttpSession session) {
        User user = authService.currentUser(session);
        if (user == null) throw new IllegalStateException("请先登录");
        return user;
    }

    private void bindRole(HttpSession session, User user) {
        session.setAttribute(AuthService.SESSION_ROLE, user.normalizedRole());
        session.setAttribute(AuthService.SESSION_FAMILY_ID, user.getFamilyId());
        session.setAttribute(AuthService.SESSION_NICKNAME, user.getNickname());
    }

    private Map<String, Object> simpleFamily(Family family, User user) {
        Map<String, Object> m = new HashMap<>();
        m.put("familyId", family.getId());
        m.put("familyName", family.getName());
        m.put("inviteCode", family.getInviteCode());
        m.put("role", user.normalizedRole());
        return m;
    }

    private void fail(Map<String, Object> result, String message) {
        result.put("code", 400);
        result.put("message", message);
    }

    @Data
    public static class NameRequest {
        private String name;
    }

    @Data
    public static class InviteRequest {
        private String inviteCode;
    }
}
