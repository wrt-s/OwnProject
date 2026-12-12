package com.wrt.excel.order.controller;

import com.wrt.excel.order.entity.Anniversary;
import com.wrt.excel.order.entity.MoodLog;
import com.wrt.excel.order.entity.Notebook;
import com.wrt.excel.order.entity.Order;
import com.wrt.excel.order.entity.OrderItem;
import com.wrt.excel.order.entity.TodoItem;
import com.wrt.excel.order.entity.User;
import com.wrt.excel.order.service.AchievementService;
import com.wrt.excel.order.service.AnniversaryService;
import com.wrt.excel.order.service.AiBotConfigService;
import com.wrt.excel.order.service.AuthService;
import com.wrt.excel.order.service.CheckinService;
import com.wrt.excel.order.service.CoinService;
import com.wrt.excel.order.service.DeepSeekService;
import com.wrt.excel.order.service.MoodService;
import com.wrt.excel.order.service.NotebookService;
import com.wrt.excel.order.service.OrderService;
import com.wrt.excel.order.service.TodoService;
import com.wrt.excel.order.service.XiaobuChatMemory;
import com.wrt.excel.order.service.XiaobuSearchIntent;
import com.wrt.excel.order.util.ClientIp;
import com.wrt.excel.system.exception.RateLimitExceededException;
import com.wrt.excel.system.interfance.OperationLogAnnotation;
import com.wrt.excel.system.service.LoveRateLimitService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.Locale;

/**
 * 小布 AI 对话：闲聊 + 点单/备忘/爱心币/心情/纪念日工具（必须真实读库/写库后才能宣称成功）。
 */
@Slf4j
@RestController
@RequestMapping("/api/ai")
@CrossOrigin(origins = "*")
@RequiredArgsConstructor
public class AiChatController {

    private static final String SESSION_HISTORY = "XIAOBU_CHAT_HISTORY";

    private final DeepSeekService deepSeekService;
    private final NotebookService notebookService;
    private final CoinService coinService;
    private final MoodService moodService;
    private final AnniversaryService anniversaryService;
    private final AuthService authService;
    private final AiBotConfigService aiBotConfigService;
    private final OrderService orderService;
    private final TodoService todoService;
    private final CheckinService checkinService;
    private final AchievementService achievementService;
    private final LoveRateLimitService loveRateLimitService;
    private final XiaobuChatMemory xiaobuChatMemory;

    /**
     * POST /api/ai/chat
     * body: { "message": "...", "history": optional [{role,content}] }
     */
    @PostMapping("/chat")
    @OperationLogAnnotation(
            module = "AI小布",
            operationType = "对话",
            description = "小布对话",
            recordParams = false,
            recordResult = false
    )
    @SuppressWarnings("unchecked")
    public Map<String, Object> chat(@RequestBody Map<String, Object> body, HttpSession session,
                                     HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();
        try {
            String message = body == null || body.get("message") == null
                    ? "" : String.valueOf(body.get("message")).trim();
            if (!StringUtils.hasText(message)) {
                result.put("code", 400);
                result.put("message", "先跟小布说点什么呀。");
                return result;
            }
            loveRateLimitService.assertChatAllowed(AuthService.sessionUserId(session), ClientIp.from(request));
            AuthService.requireSessionUserId(session);
            if (message.length() > 500) {
                message = message.substring(0, 500);
            }

            List<Map<String, String>> history = new ArrayList<>();
            Object clientHist = body.get("history");
            if (clientHist instanceof List<?> list && !list.isEmpty()) {
                for (Object o : list) {
                    if (!(o instanceof Map<?, ?> m)) continue;
                    Object role = m.get("role");
                    Object content = m.get("content");
                    if (role == null || content == null) continue;
                    String r = String.valueOf(role);
                    String c = String.valueOf(content);
                    if (("user".equals(r) || "assistant".equals(r)) && StringUtils.hasText(c)) {
                        history.add(Map.of("role", r, "content", c.length() > 800 ? c.substring(0, 800) : c));
                    }
                }
            } else {
                Object sess = session.getAttribute(SESSION_HISTORY);
                if (sess instanceof List<?> sl) {
                    for (Object o : sl) {
                        if (o instanceof Map<?, ?> m) {
                            Object role = m.get("role");
                            Object content = m.get("content");
                            if (role != null && content != null) {
                                history.add(Map.of("role", String.valueOf(role), "content", String.valueOf(content)));
                            }
                        }
                    }
                }
            }
            int maxHistory = aiBotConfigService.getMaxHistory();
            if (history.size() > maxHistory) {
                history = new ArrayList<>(history.subList(history.size() - maxHistory, history.size()));
            }

            Long sessionUid = AuthService.requireSessionUserId(session);
            Long sessionFamilyId = AuthService.sessionFamilyId(session);
            XiaobuChatMemory.State memory = xiaobuChatMemory.load(session, sessionUid, sessionFamilyId);
            Object nickObj = session.getAttribute(AuthService.SESSION_NICKNAME);
            String selfName = nickObj == null ? null : String.valueOf(nickObj);
            if (!StringUtils.hasText(memory.partnerName)) {
                try {
                    User partner = authService.findFamilyPartner(sessionUid);
                    if (partner != null) {
                        xiaobuChatMemory.rememberNames(memory, selfName, partner.getNickname());
                    } else {
                        xiaobuChatMemory.rememberNames(memory, selfName, null);
                    }
                } catch (Exception e) {
                    log.debug("读取家庭对方昵称失败，不影响对话: {}", e.toString());
                    xiaobuChatMemory.rememberNames(memory, selfName, null);
                }
            } else {
                xiaobuChatMemory.rememberNames(memory, selfName, null);
            }

            Map<String, Object> chatOut = deepSeekService.chatXiaobu(
                    message, history, xiaobuChatMemory.toBrief(memory), memory);
            boolean ok = Boolean.TRUE.equals(chatOut.get("ok"));
            int code = chatOut.get("code") instanceof Number
                    ? ((Number) chatOut.get("code")).intValue() : (ok ? 200 : 500);
            result.put("code", code);
            result.put("message", chatOut.get("message"));

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("assistant", aiBotConfigService.getDisplayName());
            data.put("reply", chatOut.get("reply"));

            String action = chatOut.get("action") == null ? null : String.valueOf(chatOut.get("action"));
            List<Map<String, Object>> bundleSpecs = extractQuerySpecs(chatOut);
            if (ok && bundleSpecs.size() > 1) {
                applyQueryBundle(session, bundleSpecs, data);
            } else if (ok && StringUtils.hasText(action) && !"chat".equals(action)) {
                data.put("action", action);
                if ("create_note".equals(action)) {
                    String title = chatOut.get("title") == null ? "" : String.valueOf(chatOut.get("title")).trim();
                    String content = chatOut.get("content") == null ? "" : String.valueOf(chatOut.get("content")).trim();
                    if (!StringUtils.hasText(content)) content = message;
                    if (!StringUtils.hasText(title)) {
                        title = content.length() > 16 ? content.substring(0, 16) : content;
                    }
                    Long uid = AuthService.forceSessionUserId(session, null);
                    Long familyId = AuthService.requireFamilyId(session);
                    Notebook note = new Notebook();
                    note.setUserId(uid);
                    note.setFamilyId(familyId);
                    note.setTitle(title);
                    note.setContent(content);
                    note.setCategory("备忘");
                    note.setIsPinned(false);
                    notebookService.addNote(note);
                    data.put("note", note);
                    if (!StringUtils.hasText(String.valueOf(data.get("reply")))) {
                        data.put("reply", "记下啦，已经放进记事本里了：「" + title + "」～");
                    }
                } else if ("clear_cart".equals(action)) {
                    // 前端清 localStorage；同步清 session，避免返回点单页又被 /api/cart 拉回
                    CartController.clear(session);
                } else if ("search_dishes".equals(action)) {
                    data.put("keyword", chatOut.get("keyword"));
                } else if ("list_dishes".equals(action) || "recommend_from_menu".equals(action)) {
                    data.put("dishes", chatOut.get("dishes"));
                    data.put("suggested", chatOut.get("suggested"));
                } else if ("add_dishes".equals(action)) {
                    Object addedObj = chatOut.get("added");
                    List<?> addedList = addedObj instanceof List<?> ? (List<?>) addedObj : List.of();
                    data.put("candidates", chatOut.get("candidates"));
                    data.put("autoAdded", chatOut.get("autoAdded"));
                    // 成功话术只能在 session 购物车确实写入后出现
                    if (addedList.isEmpty()) {
                        data.put("action", "chat");
                        data.put("added", List.of());
                        data.put("cartSynced", false);
                        data.put("reply", "呜…菜单里没有对上的菜，我没加进购物车。去「点单」挑现有的，或告诉我菜单上的菜名～");
                    } else {
                        int merged = 0;
                        try {
                            merged = CartController.mergeAdded(session, addedList);
                        } catch (Exception mergeEx) {
                            log.warn("session cart merge failed", mergeEx);
                            merged = 0;
                        }
                        List<Map<String, Object>> serverCart = CartController.snapshot(session);
                        boolean durable = merged > 0 && serverCartContainsAll(serverCart, addedList);
                        if (durable) {
                            data.put("action", "add_dishes");
                            data.put("added", addedObj);
                            data.put("cartSynced", true);
                            data.put("serverCart", serverCart);
                            data.put("reply", buildAddCartSuccessReply(addedList));
                        } else {
                            data.put("action", "chat");
                            data.put("added", List.of());
                            data.put("cartSynced", false);
                            data.put("reply", "呜…我这边没能把菜写进购物车，刚才不能算加成功。去「点单」页看看，或再说一次菜名，我再帮你加～");
                        }
                    }
                } else if ("query_coins".equals(action)) {
                    applyQueryCoins(session, data);
                } else if ("save_mood".equals(action)) {
                    applySaveMood(session, chatOut, data);
                } else if ("anni_countdown".equals(action)) {
                    applyAnniCountdown(session, chatOut, data);
                } else if ("query_orders".equals(action)) {
                    applyQueryOrders(session, chatOut, data);
                } else if ("query_todos".equals(action)) {
                    applyQueryTodos(session, chatOut, data);
                } else if ("query_notes".equals(action)) {
                    applyQueryNotes(session, chatOut, data);
                } else if ("query_checkin".equals(action)) {
                    applyQueryCheckin(session, data);
                } else if ("query_achievements".equals(action)) {
                    applyQueryAchievements(session, data);
                } else if ("query_partner".equals(action)) {
                    applyQueryPartner(session, data);
                } else if ("query_bundle".equals(action)) {
                    applyQueryBundle(session, bundleSpecs, data);
                }
            } else {
                data.put("action", "chat");
            }


            // 防御：仅当本次走过加购并明确 cartSynced=false 时，才剥掉成功话术
            // （不可用 !cartSynced：recommend 等未设置该字段时会被误伤，把「要不要加进购物车」改成失败话）
            if (data.containsKey("cartSynced") && !Boolean.TRUE.equals(data.get("cartSynced"))
                    && looksLikeAddSuccessClaim(String.valueOf(data.get("reply")))) {
                data.put("reply", "呜…我还没能确认购物车写入成功，先别当真。去「点单」页看一眼，或再说一次要加的菜～");
                data.put("action", "chat");
            }
            // 成功话术与 top-level message 对齐，避免 FE 用 r.message 回落到 DeepSeek 未确认文案
            if (Boolean.TRUE.equals(data.get("cartSynced")) && "add_dishes".equals(String.valueOf(data.get("action")))) {
                result.put("message", data.get("reply"));
            } else if (data.containsKey("cartSynced") && !Boolean.TRUE.equals(data.get("cartSynced"))) {
                result.put("message", data.get("reply"));
            }

            // 更新 session 对话历史
            List<Map<String, String>> next = new ArrayList<>(history);
            next.add(Map.of("role", "user", "content", message));
            String reply = data.get("reply") == null ? "" : String.valueOf(data.get("reply"));
            if (StringUtils.hasText(reply)) {
                next.add(Map.of("role", "assistant", "content", reply));
            }
            int maxHistorySave = aiBotConfigService.getMaxHistory();
            if (next.size() > maxHistorySave) {
                next = new ArrayList<>(next.subList(next.size() - maxHistorySave, next.size()));
            }
            session.setAttribute(SESSION_HISTORY, next);
            data.put("historySize", next.size());

            List<String> memActions = new ArrayList<>();
            Object actObj = data.get("actions");
            if (actObj instanceof List<?> al) {
                for (Object o : al) {
                    if (o == null) continue;
                    if (o instanceof Map<?, ?> m && m.get("action") != null) {
                        memActions.add(String.valueOf(m.get("action")));
                    } else {
                        memActions.add(String.valueOf(o));
                    }
                }
            }
            if (memActions.isEmpty() && data.get("action") != null) {
                memActions.add(String.valueOf(data.get("action")));
            }
            xiaobuChatMemory.rememberTurn(memory, message, reply, memActions,
                    strVal(chatOut, "status") != null ? strVal(chatOut, "status") : strVal(data, "status"),
                    strVal(chatOut, "keyword") != null ? strVal(chatOut, "keyword") : strVal(data, "keyword"));
            xiaobuChatMemory.save(session, memory);

            if (chatOut.get("replyRoute") != null) {
                data.put("replyRoute", chatOut.get("replyRoute"));
            }

            result.put("data", data);
            if (ok && result.get("message") == null) {
                result.put("message", "ok");
            }
            return result;
        } catch (RateLimitExceededException e) {
            throw e;
        } catch (Exception e) {
            log.error("小布对话失败", e);
            result.put("code", 500);
            result.put("message", "小布刚才走神了，待会再试试。");
            return result;
        }
    }

    /**
     * 查询点单方爱心币余额（家庭下 ORDERER）；读库后才回报。
     */
    private void applyQueryCoins(HttpSession session, Map<String, Object> data) {
        Long familyId = AuthService.requireFamilyId(session);
        User orderer = authService.findFamilyOrderer(familyId);
        Long coinUid = orderer != null && orderer.getId() != null
                ? orderer.getId()
                : AuthService.requireSessionUserId(session);
        Integer balance = coinService.getBalance(coinUid);
        if (balance == null) balance = 0;
        data.put("balance", balance);
        data.put("coinUserId", coinUid);
        data.put("coinScope", "orderer");
        data.put("reply", "查过啦～点单方现在有 " + balance + " 爱心币。要花的话去点单页下单就好～");
    }

    /**
     * 仅写入当前登录用户今日心情（self only）。
     */
    private void applySaveMood(HttpSession session, Map<String, Object> chatOut, Map<String, Object> data) {
        Long uid = AuthService.requireSessionUserId(session);
        Long familyId = AuthService.requireFamilyId(session);
        String mood = chatOut.get("mood") == null ? "" : String.valueOf(chatOut.get("mood")).trim();
        try {
            MoodLog saved = moodService.upsertToday(uid, familyId, mood, null);
            data.put("mood", saved);
            data.put("moodCode", mood);
            data.put("emoji", MoodService.emojiOf(mood));
            data.put("reply", "记下啦，今天的心情是「" + mood + "」" + MoodService.emojiOf(mood)
                    + "（只改你自己的，不会动到对方）。回首页就能看到心情双点更新～");
        } catch (IllegalArgumentException ex) {
            data.put("action", "chat");
            data.put("reply", "心情要选这几个之一哦：开心、平静、想你、累了、低落、生气、想吃、无聊、焦虑、睡意。你再说一次？");
        }
    }

    private void applyAnniCountdown(HttpSession session, Map<String, Object> chatOut, Map<String, Object> data) {
        Long familyId = AuthService.requireFamilyId(session);
        String keyword = chatOut.get("keyword") == null ? "" : String.valueOf(chatOut.get("keyword")).trim();
        List<Anniversary> all = anniversaryService.getUserAnniversaries(familyId);
        if (all == null) all = List.of();

        List<Map<String, Object>> rows = new ArrayList<>();
        Anniversary matched = null;
        Anniversary nearest = null;
        int nearestDays = Integer.MAX_VALUE;
        for (Anniversary a : all) {
            if (a == null || a.getDate() == null) continue;
            int days = anniversaryService.getDaysUntilAnniversary(a);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", a.getId());
            row.put("name", a.getName());
            row.put("date", a.getDate().toString());
            row.put("daysLeft", days);
            rows.add(row);
            if (StringUtils.hasText(keyword) && a.getName() != null && a.getName().contains(keyword)) {
                if (matched == null || days < anniversaryService.getDaysUntilAnniversary(matched)) {
                    matched = a;
                }
            }
            if (days < nearestDays) {
                nearestDays = days;
                nearest = a;
            }
        }
        rows.sort(Comparator.comparingInt(r -> ((Number) r.get("daysLeft")).intValue()));
        data.put("anniversaries", rows.size() > 5 ? rows.subList(0, 5) : rows);

        Anniversary pick = matched != null ? matched : nearest;
        if (pick == null) {
            data.put("reply", "家里还没有纪念日呢。你可以在纪念日页先加一个，我再帮你倒数～");
            return;
        }
        int days = anniversaryService.getDaysUntilAnniversary(pick);
        data.put("name", pick.getName());
        data.put("date", pick.getDate() == null ? null : pick.getDate().toString());
        data.put("daysLeft", days);
        if (days == 0) {
            data.put("reply", "就是今天！「" + pick.getName() + "」到啦，要不要搞点小仪式感～");
        } else {
            data.put("reply", "「" + pick.getName() + "」还有 " + days + " 天哦"
                    + (matched == null && rows.size() > 1 ? "（最近的一个）" : "") + "～");
        }
    }

   private void applyQueryOrders(HttpSession session, Map<String, Object> chatOut, Map<String, Object> data) {
        Long uid = AuthService.requireSessionUserId(session);
        boolean chef = AuthService.isChefSession(session);
        // ORDERER 只看自己的；CHEF 沿用 /api/order/list 可见范围
        List<Order> orders = chef ? orderService.getAllOrders() : orderService.getUserOrders(uid);
        if (orders == null) orders = List.of();
        String keyword = strVal(chatOut, "keyword");
        String status = strVal(chatOut, "status");

        List<Order> matched = new ArrayList<>();
        for (Order o : orders) {
            if (o == null) continue;
            if (!XiaobuSearchIntent.orderStatusMatches(o.getStatus(), status)) continue;
            if (StringUtils.hasText(keyword) && !orderMatchesKeyword(o, keyword)) continue;
            matched.add(o);
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        int limit = StringUtils.hasText(keyword) || StringUtils.hasText(status) ? 10 : 5;
        for (Order o : matched) {
            if (rows.size() >= limit) break;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", o.getId());
            row.put("orderNo", o.getOrderNo());
            row.put("status", o.getStatus());
            row.put("statusLabel", orderStatusLabel(o.getStatus()));
            String summary = o.getPriceSummary();
            if (!StringUtils.hasText(summary) && o.getTotalPrice() != null) {
                summary = o.getTotalPrice() + " 爱心币";
            }
            row.put("priceSummary", summary);
            row.put("dishes", orderDishesSummary(o, 4));
            row.put("createdAt", o.getCreatedAt() == null ? null : o.getCreatedAt().toString());
            rows.add(row);
        }
        data.put("orders", rows);
        data.put("total", orders.size());
        data.put("matchedCount", matched.size());
        data.put("keyword", keyword);
        data.put("status", status);
        data.put("scope", chef ? "chef" : "self");
        data.put("navigate", "/order-history");

        if (orders.isEmpty()) {
            data.put("reply", chef
                    ? "暂时还没有订单呢。有人下单后我会在订单页帮你盯着～"
                    : "你还没有订单呢。想吃的话去点单页挑几道，或者跟我说菜名，我帮你加进购物车～");
            return;
        }
        if (matched.isEmpty()) {
            data.put("reply", "我查过" + orderFilterDesc(status, chef) + "啦，"
                    + (StringUtils.hasText(keyword) ? "没有和「" + keyword + "」有关的订单。" : "没有符合条件的订单。")
                    + "要不去「订单」页再翻一眼？");
            return;
        }

        StringBuilder sb = new StringBuilder();
        if (StringUtils.hasText(keyword) || StringUtils.hasText(status)) {
            sb.append("查过啦，").append(orderFilterDesc(status, chef));
            if (StringUtils.hasText(keyword)) {
                sb.append("里和「").append(keyword).append("」有关的有 ").append(matched.size()).append(" 单");
            } else {
                sb.append("一共 ").append(matched.size()).append(" 单");
            }
            sb.append("：");
        } else if (chef) {
            sb.append("查过啦，一共 ").append(orders.size()).append(" 单，最近 ").append(rows.size()).append(" 单：");
        } else {
            sb.append("查过啦，你一共有 ").append(orders.size()).append(" 单，最近 ").append(rows.size()).append(" 单：");
        }
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            sb.append("\n").append(i + 1).append(". ");
            String no = row.get("orderNo") == null ? "" : String.valueOf(row.get("orderNo"));
            if (no.length() > 8) {
                no = no.substring(Math.max(0, no.length() - 6));
            }
            sb.append("#").append(no).append("  ").append(row.get("statusLabel"));
            Object dishes = row.get("dishes");
            if (dishes != null && StringUtils.hasText(String.valueOf(dishes))) {
                sb.append("  ").append(dishes);
            }
            Object ps = row.get("priceSummary");
            if (ps != null && StringUtils.hasText(String.valueOf(ps))) {
                sb.append("  ·  ").append(ps);
            }
        }
        if (matched.size() > rows.size()) {
            sb.append("\n还有 ").append(matched.size() - rows.size()).append(" 单，去「订单」页看全部～");
        } else {
            sb.append("\n要看全部可以去「订单」页～");
        }
        data.put("reply", sb.toString());
    }

    private void applyQueryTodos(HttpSession session, Map<String, Object> chatOut, Map<String, Object> data) {
        Long familyId = AuthService.requireFamilyId(session);
        List<TodoItem> all = todoService.getUserTodos(familyId);
        if (all == null) all = List.of();
        String keyword = strVal(chatOut, "keyword");
        String status = strVal(chatOut, "status");
        boolean hasKeyword = StringUtils.hasText(keyword);

        List<TodoItem> pending = new ArrayList<>();
        List<TodoItem> done = new ArrayList<>();
        List<TodoItem> matched = new ArrayList<>();
        for (TodoItem t : all) {
            if (t == null) continue;
            if (XiaobuSearchIntent.isCompletedTodo(t.getStatus())) {
                done.add(t);
            } else {
                pending.add(t);
            }
            if (!XiaobuSearchIntent.todoStatusMatches(t.getStatus(), status, hasKeyword)) continue;
            if (hasKeyword && !todoMatchesKeyword(t, keyword)) continue;
            matched.add(t);
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        int limit = 8;
        for (TodoItem t : matched) {
            if (rows.size() >= limit) break;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", t.getId());
            row.put("title", t.getTitle());
            row.put("description", t.getDescription());
            row.put("status", t.getStatus());
            row.put("statusLabel", XiaobuSearchIntent.todoStatusLabel(t.getStatus()));
            row.put("assignee", t.getAssignee());
            row.put("dueDate", t.getDueDate() == null ? null : t.getDueDate().toString());
            row.put("completedAt", t.getCompletedAt() == null ? null : t.getCompletedAt().toString());
            row.put("priority", t.getPriority());
            rows.add(row);
        }
        data.put("todos", rows);
        data.put("pendingCount", pending.size());
        data.put("completedCount", done.size());
        data.put("matchedCount", matched.size());
        data.put("total", all.size());
        data.put("keyword", keyword);
        data.put("status", status);
        data.put("navigate", "/todos");

        if (all.isEmpty()) {
            data.put("reply", "家里还没有待办呢。去「待办」页加一条，或者跟我说「记一下备忘」也可以～");
            return;
        }
        if (matched.isEmpty()) {
            data.put("reply", "我查过" + todoFilterDesc(status, hasKeyword) + "啦，"
                    + (hasKeyword ? "标题和描述里都没有和「" + keyword + "」有关的。" : "没有符合条件的待办。")
                    + "要不去「待办」页再翻一眼？");
            return;
        }

        boolean listingDefaultPending = !hasKeyword && !StringUtils.hasText(status);
        StringBuilder sb = new StringBuilder();
        if (hasKeyword || StringUtils.hasText(status)) {
            sb.append("查过啦，").append(todoFilterDesc(status, hasKeyword));
            if (hasKeyword) {
                sb.append("里和「").append(keyword).append("」有关的有 ").append(matched.size()).append(" 项");
            } else {
                sb.append("一共 ").append(matched.size()).append(" 项");
            }
            sb.append("：");
        } else {
            sb.append("查过啦，还有 ").append(pending.size()).append(" 项待办");
            if (!done.isEmpty()) {
                sb.append("（已完成 ").append(done.size()).append(" 项）");
            }
            sb.append("：");
        }
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            sb.append("\n").append(i + 1).append(". ").append(row.get("title") == null ? "未命名" : row.get("title"));
            Object label = row.get("statusLabel");
            if (!listingDefaultPending && label != null) {
                sb.append("（").append(label);
                if (row.get("dueDate") != null) {
                    sb.append("，截止 ").append(row.get("dueDate"));
                }
                sb.append("）");
            } else if (row.get("dueDate") != null) {
                sb.append("（截止 ").append(row.get("dueDate")).append("）");
            }
            if (row.get("assignee") != null && StringUtils.hasText(String.valueOf(row.get("assignee")))) {
                sb.append("  ·  ").append(row.get("assignee"));
            }
            if (hasKeyword && !XiaobuSearchIntent.containsIgnoreCase(
                    row.get("title") == null ? "" : String.valueOf(row.get("title")), keyword)
                    && XiaobuSearchIntent.containsIgnoreCase(
                    row.get("description") == null ? "" : String.valueOf(row.get("description")), keyword)) {
                sb.append("（描述里提到了）");
            }
        }
        if (matched.size() > rows.size()) {
            sb.append("\n还有 ").append(matched.size() - rows.size()).append(" 项，去「待办」页看全部～");
        } else {
            sb.append("\n去「待办」页可以勾掉或补充～");
        }
        data.put("reply", sb.toString());
    }

    private void applyQueryNotes(HttpSession session, Map<String, Object> chatOut, Map<String, Object> data) {
        Long familyId = AuthService.requireFamilyId(session);
        String keyword = strVal(chatOut, "keyword");
        List<Notebook> all = notebookService.getUserNotes(familyId);
        if (all == null) all = List.of();

        List<Notebook> matched = new ArrayList<>();
        for (Notebook n : all) {
            if (n == null) continue;
            if (StringUtils.hasText(keyword) && !noteMatchesKeyword(n, keyword)) continue;
            matched.add(n);
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        int limit = 8;
        for (Notebook n : matched) {
            if (rows.size() >= limit) break;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", n.getId());
            row.put("title", n.getTitle());
            row.put("category", n.getCategory());
            row.put("isPinned", n.getIsPinned());
            row.put("excerpt", noteExcerpt(n.getContent(), 24));
            row.put("updatedAt", n.getUpdatedAt() == null ? null : n.getUpdatedAt().toString());
            rows.add(row);
        }
        data.put("notes", rows);
        data.put("total", all.size());
        data.put("matchedCount", matched.size());
        data.put("keyword", keyword);
        data.put("navigate", "/notebook");

        if (all.isEmpty()) {
            data.put("reply", "记事本还是空的呢。跟我说「记一下……」，我可以帮你写一条～");
            return;
        }
        if (matched.isEmpty()) {
            data.put("reply", "我查过记事本啦，标题和正文里都没有和「" + keyword + "」有关的。要不去「记事本」页再翻一眼？");
            return;
        }

        StringBuilder sb = new StringBuilder();
        if (StringUtils.hasText(keyword)) {
            sb.append("查过啦，记事本里和「").append(keyword).append("」有关的有 ").append(matched.size()).append(" 条：");
        } else {
            sb.append("查过啦，记事本里一共 ").append(all.size()).append(" 条，最近 ").append(rows.size()).append(" 条：");
        }
        for (int i = 0; i < rows.size(); i++) {
            Map<String, Object> row = rows.get(i);
            sb.append("\n").append(i + 1).append(". ");
            String title = row.get("title") == null || !StringUtils.hasText(String.valueOf(row.get("title")))
                    ? "未命名" : String.valueOf(row.get("title"));
            sb.append(title);
            if (Boolean.TRUE.equals(row.get("isPinned"))) {
                sb.append("（置顶）");
            }
            Object excerpt = row.get("excerpt");
            if (excerpt != null && StringUtils.hasText(String.valueOf(excerpt))
                    && !String.valueOf(excerpt).equals(title)) {
                sb.append("  ·  ").append(excerpt);
            }
        }
        if (matched.size() > rows.size()) {
            sb.append("\n还有 ").append(matched.size() - rows.size()).append(" 条，去「记事本」页看全部～");
        } else {
            sb.append("\n去「记事本」页可以查看或补充～");
        }
        data.put("reply", sb.toString());
    }

    private static boolean todoMatchesKeyword(TodoItem t, String keyword) {
        return XiaobuSearchIntent.containsIgnoreCase(t.getTitle(), keyword)
                || XiaobuSearchIntent.containsIgnoreCase(t.getDescription(), keyword);
    }

    private static boolean noteMatchesKeyword(Notebook n, String keyword) {
        return XiaobuSearchIntent.containsIgnoreCase(n.getTitle(), keyword)
                || XiaobuSearchIntent.containsIgnoreCase(n.getContent(), keyword);
    }

    private static boolean orderMatchesKeyword(Order o, String keyword) {
        if (o.getItems() != null) {
            for (OrderItem item : o.getItems()) {
                if (item != null && XiaobuSearchIntent.containsIgnoreCase(item.getDishName(), keyword)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String orderDishesSummary(Order o, int max) {
        if (o == null || o.getItems() == null || o.getItems().isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        int named = 0;
        int shown = 0;
        for (OrderItem it : o.getItems()) {
            if (it == null || !StringUtils.hasText(it.getDishName())) continue;
            named++;
            if (shown >= max) continue;
            if (shown > 0) sb.append("、");
            sb.append(it.getDishName());
            if (it.getQuantity() != null && it.getQuantity() > 1) {
                sb.append("×").append(it.getQuantity());
            }
            shown++;
        }
        if (named > shown) sb.append("等");
        return sb.toString();
    }

    private static String noteExcerpt(String content, int maxChars) {
        if (!StringUtils.hasText(content)) return "";
        String s = content.replaceAll("\\s+", " ").trim();
        if (s.length() <= maxChars) return s;
        return s.substring(0, maxChars) + "…";
    }

    private static String todoFilterDesc(String status, boolean hasKeyword) {
        if ("completed".equals(status)) return "已完成的待办";
        if ("pending".equals(status)) return "未完成的待办";
        if ("all".equals(status) || hasKeyword) return "待办";
        return "待办";
    }

    private static String orderFilterDesc(String status, boolean chef) {
        String who = chef ? "订单" : "你的订单";
        if ("completed".equals(status)) return "已完成的" + who;
        if ("pending".equals(status)) return "未完成的" + who;
        if ("cancelled".equals(status)) return "已取消的" + who;
        if ("received".equals(status)) return "待接单的" + who;
        if ("cooking".equals(status)) return "制作中的" + who;
        if ("ready".equals(status)) return "待取餐的" + who;
        return who;
    }

    private static String strVal(Map<String, Object> src, String key) {
        if (src == null || src.get(key) == null) return null;
        String s = String.valueOf(src.get(key)).trim();
        return StringUtils.hasText(s) ? s : null;
    }

    private void applyQueryCheckin(HttpSession session, Map<String, Object> data) {
        Long uid = AuthService.requireSessionUserId(session);
        Map<String, Object> stats = checkinService.getCheckinStats(uid);
        if (stats == null) stats = new LinkedHashMap<>();
        boolean today = Boolean.TRUE.equals(stats.get("isCheckedInToday"));
        data.put("checkedInToday", today);
        data.put("stats", stats);
        data.put("totalDays", stats.get("totalDays"));
        data.put("monthDays", stats.get("monthDays"));
        data.put("continuousDays", stats.getOrDefault("currentContinuousDays", stats.get("continuousDays")));
        data.put("navigate", "/checkin");
        int streak = toInt(stats.get("currentContinuousDays"), toInt(stats.get("continuousDays"), 0));
        int total = toInt(stats.get("totalDays"), 0);
        int month = toInt(stats.get("monthDays"), 0);
        if (today) {
            data.put("reply", "今天已经签过到啦～连续 " + streak + " 天，本月 " + month + " 天，累计 " + total
                    + " 天。去「签到」页也能看到日历～");
        } else {
            data.put("reply", "今天还没签到哦。当前连续 " + streak + " 天，本月 " + month + " 天，累计 " + total
                    + " 天。去「签到」页点一下就好（我这边先只帮你查，不代签）～");
        }
    }

    private void applyQueryAchievements(HttpSession session, Map<String, Object> data) {
        Long uid = AuthService.requireSessionUserId(session);
        Map<String, Object> stats = achievementService.getAchievementStats(uid);
        List<Map<String, Object>> unlocked = achievementService.getUserUnlockedAchievements(uid);
        if (stats == null) stats = new LinkedHashMap<>();
        if (unlocked == null) unlocked = List.of();
        data.put("stats", stats);
        data.put("unlockedCount", stats.get("unlockedCount"));
        data.put("totalCount", stats.get("totalAchievements"));
        data.put("completionRate", stats.get("completionRate"));
        List<Map<String, Object>> brief = new ArrayList<>();
        for (Map<String, Object> u : unlocked) {
            if (u == null || brief.size() >= 8) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", u.get("id"));
            row.put("name", u.get("name"));
            row.put("unlockedAt", u.get("unlockedAt"));
            brief.add(row);
        }
        data.put("unlocked", brief);
        data.put("navigate", "/achievements");
        Object unlockedCount = stats.get("unlockedCount");
        Object total = stats.get("totalAchievements");
        Object rate = stats.get("completionRate");
        if (unlocked.isEmpty()) {
            data.put("reply", "还没有解锁成就呢（进度 0/" + (total == null ? 0 : total) + "）。去「成就」页看看都有哪些目标～");
            return;
        }
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < brief.size(); i++) {
            if (i > 0) names.append("、");
            names.append(brief.get(i).get("name"));
        }
        String more = unlocked.size() > brief.size() ? " 等 " + unlocked.size() + " 个" : "";
        data.put("reply", "查过啦，已解锁 " + unlockedCount + "/" + total + "（完成度 " + rate + "%）："
                + names + more + "。去「成就」页看全部～");
    }

    private static String orderStatusLabel(String status) {
        if (status == null || status.isBlank()) return "未知";
        String key = status.trim().toLowerCase(Locale.ROOT);
        return switch (key) {
            case "pending", "confirmed", "received" -> "待接单";
            case "cooking", "preparing" -> "制作中";
            case "ready", "delivered" -> "待取餐";
            case "completed" -> "已完成";
            case "cancelled", "canceled" -> "已取消";
            default -> status;
        };
    }

    private static int toInt(Object v, int fallback) {
        if (v instanceof Number n) return n.intValue();
        if (v != null) {
            try {
                return Integer.parseInt(String.valueOf(v).trim());
            } catch (Exception ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static boolean looksLikeAddSuccessClaim(String reply) {
        if (reply == null || reply.isEmpty()) return false;
        // 否定 / 征求确认：不算成功宣称（避免误伤推荐话术「要不要加进购物车」）
        if (reply.contains("没加") || reply.contains("没有加") || reply.contains("未能")
                || reply.contains("要不要") || reply.contains("能不能") || reply.contains("先别当真")
                || reply.contains("还没能")) {
            return false;
        }
        return reply.contains("已加入") || reply.contains("加好了") || reply.contains("已经加进")
                || reply.contains("已为你匹配并加入") || reply.contains("已经加进购物车")
                || reply.contains("帮你加进购物车了") || reply.contains("加进购物车啦")
                || reply.contains("加进购物车了");
    }

    private static String buildAddCartSuccessReply(List<?> addedList) {
        StringBuilder names = new StringBuilder();
        int n = 0;
        for (Object o : addedList) {
            if (!(o instanceof Map<?, ?> m)) continue;
            Object name = m.get("dishName") != null ? m.get("dishName") : m.get("name");
            Object qty = m.get("quantity") != null ? m.get("quantity") : m.get("qty");
            if (name == null) continue;
            if (n > 0) names.append("、");
            names.append(name).append("×").append(qty == null ? "1" : String.valueOf(qty));
            n++;
        }
        if (n == 0) {
            return "好～已经加进购物车啦，去点单页确认一下呀～";
        }
        return "好～已为你匹配并加入：" + names + " 请到购物车确认呀～";
    }

    @SuppressWarnings("unchecked")
    private static boolean serverCartContainsAll(List<Map<String, Object>> serverCart, List<?> addedList) {
        if (serverCart == null || serverCart.isEmpty() || addedList == null || addedList.isEmpty()) {
            return false;
        }
        java.util.Set<Long> have = new java.util.HashSet<>();
        for (Map<String, Object> row : serverCart) {
            Object id = row.get("dishId");
            if (id instanceof Number) have.add(((Number) id).longValue());
        }
        int need = 0;
        int ok = 0;
        for (Object o : addedList) {
            if (!(o instanceof Map<?, ?> m)) continue;
            Object raw = m.get("dishId") != null ? m.get("dishId") : m.get("id");
            if (raw == null) continue;
            long id;
            try { id = Long.parseLong(String.valueOf(raw)); } catch (Exception e) { continue; }
            if (id <= 0) continue;
            need++;
            if (have.contains(id)) ok++;
        }
        return need > 0 && ok == need;
    }

    private void applyQueryBundle(HttpSession session, List<Map<String, Object>> specs, Map<String, Object> data) {
        if (specs == null || specs.isEmpty()) {
            data.put("action", "chat");
            data.put("reply", "嗯嗯，你再说具体一点，我再帮你查～");
            return;
        }
        List<String> actionNames = new ArrayList<>();
        List<Map<String, String>> navs = new ArrayList<>();
        StringBuilder reply = new StringBuilder();
        for (Map<String, Object> spec : specs) {
            if (spec == null) continue;
            String action = strVal(spec, "action");
            if (!XiaobuSearchIntent.isReadQueryAction(action)) continue;
            Map<String, Object> slice = new LinkedHashMap<>();
            applyReadQuery(session, action, spec, slice);
            mergeQuerySlice(data, action, slice);
            String sliceReply = slice.get("reply") == null ? "" : String.valueOf(slice.get("reply"));
            if (StringUtils.hasText(sliceReply)) {
                if (reply.length() > 0) reply.append("\n\n");
                if (specs.size() > 1) {
                    reply.append("【").append(XiaobuSearchIntent.sectionTitle(action)).append("】\n");
                }
                reply.append(sliceReply);
            }
            actionNames.add(action);
            Object nav = slice.get("navigate");
            if (nav != null && StringUtils.hasText(String.valueOf(nav))) {
                Map<String, String> row = new LinkedHashMap<>();
                row.put("path", String.valueOf(nav));
                row.put("label", XiaobuSearchIntent.sectionTitle(action));
                navs.add(row);
            }
        }
        if (actionNames.isEmpty()) {
            data.put("action", "chat");
            if (!StringUtils.hasText(String.valueOf(data.get("reply")))) {
                data.put("reply", "嗯嗯，你再说具体一点，我再帮你查～");
            }
            return;
        }
        data.put("action", actionNames.size() == 1 ? actionNames.get(0) : "query_bundle");
        data.put("actions", actionNames);
        data.put("reply", reply.toString());
        if (navs.size() == 1) {
            data.put("navigate", navs.get(0).get("path"));
        } else if (navs.size() > 1) {
            data.put("navigate", navs.get(0).get("path"));
            data.put("navigates", navs);
        }
    }

    private void applyReadQuery(HttpSession session, String action, Map<String, Object> chatOut, Map<String, Object> data) {
        switch (action) {
            case XiaobuSearchIntent.QUERY_TODOS -> applyQueryTodos(session, chatOut, data);
            case XiaobuSearchIntent.QUERY_ORDERS -> applyQueryOrders(session, chatOut, data);
            case XiaobuSearchIntent.QUERY_NOTES -> applyQueryNotes(session, chatOut, data);
            case XiaobuSearchIntent.QUERY_CHECKIN -> applyQueryCheckin(session, data);
            case XiaobuSearchIntent.QUERY_ACHIEVEMENTS -> applyQueryAchievements(session, data);
            case XiaobuSearchIntent.QUERY_COINS -> applyQueryCoins(session, data);
            case XiaobuSearchIntent.ANNI_COUNTDOWN -> applyAnniCountdown(session, chatOut, data);
            case XiaobuSearchIntent.QUERY_PARTNER -> applyQueryPartner(session, data);
            default -> {
            }
        }
    }

    private static void mergeQuerySlice(Map<String, Object> data, String action, Map<String, Object> slice) {
        if (data == null || slice == null) return;
        switch (action == null ? "" : action) {
            case XiaobuSearchIntent.QUERY_TODOS -> {
                data.put("todos", slice.get("todos"));
                data.put("pendingCount", slice.get("pendingCount"));
                data.put("completedCount", slice.get("completedCount"));
                data.put("todoMatchedCount", slice.get("matchedCount"));
            }
            case XiaobuSearchIntent.QUERY_ORDERS -> {
                data.put("orders", slice.get("orders"));
                data.put("orderMatchedCount", slice.get("matchedCount"));
                data.put("orderScope", slice.get("scope"));
            }
            case XiaobuSearchIntent.QUERY_NOTES -> data.put("notes", slice.get("notes"));
            case XiaobuSearchIntent.QUERY_CHECKIN -> {
                data.put("checkedInToday", slice.get("checkedInToday"));
                data.put("checkinStats", slice.get("stats"));
            }
            case XiaobuSearchIntent.QUERY_ACHIEVEMENTS -> {
                data.put("achievementStats", slice.get("stats"));
                data.put("unlocked", slice.get("unlocked"));
            }
            case XiaobuSearchIntent.QUERY_COINS -> {
                data.put("balance", slice.get("balance"));
                data.put("coinUserId", slice.get("coinUserId"));
            }
            case XiaobuSearchIntent.ANNI_COUNTDOWN -> {
                data.put("anniversaries", slice.get("anniversaries"));
                data.put("name", slice.get("name"));
                data.put("daysLeft", slice.get("daysLeft"));
            }
            case XiaobuSearchIntent.QUERY_PARTNER -> data.put("partnerName", slice.get("partnerName"));
            default -> {
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> extractQuerySpecs(Map<String, Object> chatOut) {
        List<Map<String, Object>> specs = new ArrayList<>();
        if (chatOut == null) return specs;
        Object raw = chatOut.get("actions");
        if (raw instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> m) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    if (m.get("action") != null) row.put("action", m.get("action"));
                    if (m.get("status") != null) row.put("status", m.get("status"));
                    if (m.get("keyword") != null) row.put("keyword", m.get("keyword"));
                    if (XiaobuSearchIntent.isReadQueryAction(strVal(row, "action"))) {
                        specs.add(row);
                    }
                }
            }
        }
        if (specs.isEmpty()) {
            String action = strVal(chatOut, "action");
            if (XiaobuSearchIntent.isReadQueryAction(action)) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("action", action);
                if (chatOut.get("status") != null) row.put("status", chatOut.get("status"));
                if (chatOut.get("keyword") != null) row.put("keyword", chatOut.get("keyword"));
                specs.add(row);
            }
        }
        return specs;
    }

    private void applyQueryPartner(HttpSession session, Map<String, Object> data) {
        Long uid = AuthService.requireSessionUserId(session);
        User partner = authService.findFamilyPartner(uid);
        String name = partner == null ? null : partner.getNickname();
        if (!StringUtils.hasText(name)) {
            data.put("reply", "我还没查到家里另一位的名字呢。可能还没设置昵称～");
            return;
        }
        data.put("partnerName", name);
        data.put("reply", "同一家里的对方叫「" + name + "」呀～");
    }

    /** 清空服务端会话历史 */
    @PostMapping("/chat/reset")
    public Map<String, Object> reset(HttpSession session, HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();
        try {
            loveRateLimitService.assertChatAllowed(AuthService.sessionUserId(session), ClientIp.from(request));
            AuthService.requireSessionUserId(session);
            session.removeAttribute(SESSION_HISTORY);
            xiaobuChatMemory.clear(session);
            result.put("code", 200);
            result.put("message", "已开启新对话");
            result.put("data", Map.of("assistant", aiBotConfigService.getDisplayName()));
        } catch (RateLimitExceededException e) {
            throw e;
        } catch (Exception e) {
            result.put("code", 500);
            result.put("message", e.getMessage());
        }
        return result;
    }
}
