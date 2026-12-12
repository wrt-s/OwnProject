package com.wrt.excel.order.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 页面控制器
 */
@Slf4j
@Controller
public class PageController {

    @GetMapping("/")
    public String index() {
        return "index";
    }

    /** Legacy /orders bookmark → home orders tab */
    @GetMapping("/orders")
    public String ordersRedirect() {
        return "redirect:/?tab=orders";
    }

    /** H5 登录页 */
    @GetMapping("/login")
    public String login() {
        return "login";
    }

    /** H5 注册页（创建/加入家庭） */
    @GetMapping("/register")
    public String register() {
        return "register";
    }

    /** 家庭管理页 */
    @GetMapping("/family")
    public String family() {
        return "family";
    }

    /** 一二布布图库页 */
    @GetMapping("/gallery")
    public String gallery() {
        return "gallery";
    }

    /** 个人资料：昵称、头像、密码 */
    @GetMapping("/profile")
    public String profile() {
        return "profile";
    }

    @GetMapping("/admin")
    public String admin() {
        return "admin";
    }

    @GetMapping("/order-history")
    public String orderHistory() {
        return "order-history";
    }

    @GetMapping("/coin-management")
    public String coinManagement() {
        return "coin-management";
    }

    @GetMapping("/favorites")
    public String favorites() {
        return "favorites";
    }

    @GetMapping("/anniversaries")
    public String anniversaries() {
        return "anniversaries";
    }

    @GetMapping("/todos")
    public String todos() {
        return "todos";
    }

    @GetMapping("/achievements")
    public String achievements() {
        return "achievements";
    }

    @GetMapping("/checkin")
    public String checkin() {
        return "checkin";
    }

    @GetMapping("/lottery")
    public String lottery() {
        return "lottery";
    }

    @GetMapping("/betting")
    public String betting() {
        return "betting";
    }

    @GetMapping("/feeding-game")
    public String feedingGame() {
        return "feeding-game";
    }

    @GetMapping("/dashboard")
    public String dashboard() {
        return "dashboard";
    }

    @GetMapping("/notebook")
    public String notebook() {
        return "notebook";
    }

    @GetMapping("/mood")
    public String mood() {
        return "mood";
    }

    @GetMapping("/ai-chat")
    public String aiChat() {
        return "ai-chat";
    }

    /** 小布参数管理（仅做餐方，拦截器校验） */
    @GetMapping("/ai-settings")
    public String aiSettings() {
        return "ai-settings";
    }

    @GetMapping("/blindbox")
    public String blindbox() {
        return "blindbox";
    }

    @GetMapping("/family-location")
    public String familyLocation() {
        return "family-location";
    }

    @GetMapping("/wish")
    public String wish() {
        return "wish";
    }

    @GetMapping("/taste")
    public String taste() {
        return "taste";
    }

    @GetMapping("/quiz")
    public String quiz() {
        return "quiz";
    }

    @GetMapping("/fortune")
    public String fortune() {
        return "fortune";
    }

    @GetMapping("/dream")
    public String dream() {
        return "dream";
    }

    @GetMapping("/period")
    public String period() {
        return "period";
    }
}
