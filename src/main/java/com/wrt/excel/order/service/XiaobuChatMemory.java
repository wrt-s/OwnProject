package com.wrt.excel.order.service;

import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 小布第二步短期记忆：只存在当前登录 Session 里，带短 TTL 和条数上限。
 * 按 userId + familyId 校验，避免串到别人的会话；不把整段长历史或库数据塞进 prompt。
 */
@Service
public class XiaobuChatMemory {

    public static final String SESSION_KEY = "XIAOBU_SHORT_MEMORY";

    /** 最多保留 6 条（约 3 轮），适应 2G 内存。 */
    public static final int MAX_TURNS = 6;
    public static final int MAX_TURN_CHARS = 120;
    public static final int MAX_BRIEF_CHARS = 480;
    public static final long TTL_MILLIS = 30L * 60L * 1000L;

    public static final class Turn implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;
        public String role;
        public String summary;
    }

    public static final class State implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;
        public Long userId;
        public Long familyId;
        public long updatedAt;
        public String selfName;
        public String partnerName;
        public List<String> lastActions = new ArrayList<>();
        public String lastStatus;
        public String lastKeyword;
        public List<Turn> turns = new ArrayList<>();
    }

    public State load(HttpSession session, Long userId, Long familyId) {
        State fresh = newState(userId, familyId);
        if (session == null || userId == null || familyId == null) {
            return fresh;
        }
        Object raw = session.getAttribute(SESSION_KEY);
        if (!(raw instanceof State state)) {
            return fresh;
        }
        if (!Objects.equals(state.userId, userId) || !Objects.equals(state.familyId, familyId)) {
            session.removeAttribute(SESSION_KEY);
            return fresh;
        }
        if (state.updatedAt > 0 && System.currentTimeMillis() - state.updatedAt > TTL_MILLIS) {
            session.removeAttribute(SESSION_KEY);
            return fresh;
        }
        if (state.lastActions == null) state.lastActions = new ArrayList<>();
        if (state.turns == null) state.turns = new ArrayList<>();
        return state;
    }

    public void save(HttpSession session, State state) {
        if (session == null || state == null) return;
        state.updatedAt = System.currentTimeMillis();
        session.setAttribute(SESSION_KEY, state);
    }

    public void clear(HttpSession session) {
        if (session != null) {
            session.removeAttribute(SESSION_KEY);
        }
    }

    public void rememberNames(State state, String selfName, String partnerName) {
        if (state == null) return;
        if (StringUtils.hasText(selfName) && !StringUtils.hasText(state.selfName)) {
            state.selfName = clip(selfName, 32);
        }
        if (StringUtils.hasText(partnerName) && !StringUtils.hasText(state.partnerName)) {
            state.partnerName = clip(partnerName, 32);
        }
    }

    public void rememberTurn(State state, String userText, String reply,
                             List<String> actions, String status, String keyword) {
        if (state == null) return;
        appendTurn(state, "user", userText);
        appendTurn(state, "assistant", reply);
        List<String> queryActions = new ArrayList<>();
        if (actions != null) {
            for (String a : actions) {
                if (!StringUtils.hasText(a)) continue;
                if ("chat".equals(a) || "query_bundle".equals(a)) continue;
                if (!XiaobuSearchIntent.isReadQueryAction(a)) continue;
                if (queryActions.contains(a)) continue;
                queryActions.add(a);
            }
        }
        if (!queryActions.isEmpty()) {
            state.lastActions = queryActions;
            state.lastStatus = StringUtils.hasText(status) ? clip(status, 32) : null;
            state.lastKeyword = StringUtils.hasText(keyword) ? clip(keyword, 40) : null;
        }
    }

    public String toBrief(State state) {
        if (state == null) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("【会话记忆（仅供衔接，不要编造这里没有的事，也不要输出这段说明）】");
        boolean any = false;
        if (StringUtils.hasText(state.selfName) || StringUtils.hasText(state.partnerName)) {
            sb.append("\n");
            if (StringUtils.hasText(state.selfName)) {
                sb.append("当前用户：").append(state.selfName).append("。");
                any = true;
            }
            if (StringUtils.hasText(state.partnerName)) {
                sb.append("同一家庭的对方：").append(state.partnerName).append("。");
                any = true;
            }
        }
        if (state.lastActions != null && !state.lastActions.isEmpty()) {
            sb.append("\n最近查询过：").append(String.join("、", labelActions(state.lastActions)));
            if (StringUtils.hasText(state.lastStatus) || StringUtils.hasText(state.lastKeyword)) {
                sb.append("（");
                if (StringUtils.hasText(state.lastStatus)) {
                    sb.append("状态 ").append(state.lastStatus);
                }
                if (StringUtils.hasText(state.lastKeyword)) {
                    if (StringUtils.hasText(state.lastStatus)) sb.append("，");
                    sb.append("关键词「").append(state.lastKeyword).append("」");
                }
                sb.append("）");
            }
            sb.append("。");
            any = true;
        }
        if (state.turns != null && !state.turns.isEmpty()) {
            sb.append("\n最近对话要点：");
            int from = Math.max(0, state.turns.size() - 4);
            for (int i = from; i < state.turns.size(); i++) {
                Turn t = state.turns.get(i);
                if (t == null || !StringUtils.hasText(t.summary)) continue;
                String role = "assistant".equals(t.role) ? "小布" : "用户";
                sb.append("\n").append(role).append("：").append(t.summary);
                any = true;
            }
        }
        if (!any) return "";
        String brief = sb.toString();
        if (brief.length() > MAX_BRIEF_CHARS) {
            brief = brief.substring(0, MAX_BRIEF_CHARS) + "…";
        }
        return brief;
    }

    private static State newState(Long userId, Long familyId) {
        State s = new State();
        s.userId = userId;
        s.familyId = familyId;
        s.updatedAt = System.currentTimeMillis();
        return s;
    }

    private static void appendTurn(State state, String role, String text) {
        String summary = clip(flatten(text), MAX_TURN_CHARS);
        if (!StringUtils.hasText(summary)) return;
        Turn t = new Turn();
        t.role = role;
        t.summary = summary;
        state.turns.add(t);
        if (state.turns.size() > MAX_TURNS) {
            state.turns = new ArrayList<>(state.turns.subList(state.turns.size() - MAX_TURNS, state.turns.size()));
        }
    }

    private static List<String> labelActions(List<String> actions) {
        List<String> out = new ArrayList<>();
        for (String a : actions) {
            String label = switch (a == null ? "" : a) {
                case XiaobuSearchIntent.QUERY_TODOS -> "待办";
                case XiaobuSearchIntent.QUERY_ORDERS -> "订单";
                case XiaobuSearchIntent.QUERY_NOTES -> "记事本";
                case XiaobuSearchIntent.QUERY_CHECKIN -> "签到";
                case XiaobuSearchIntent.QUERY_ACHIEVEMENTS -> "成就";
                case XiaobuSearchIntent.QUERY_COINS -> "爱心币";
                case XiaobuSearchIntent.ANNI_COUNTDOWN -> "纪念日";
                case XiaobuSearchIntent.QUERY_PARTNER -> "对方名字";
                default -> null;
            };
            if (label != null && !out.contains(label)) out.add(label);
        }
        return out;
    }

    private static String flatten(String text) {
        if (text == null) return "";
        return text.replace('\r', ' ').replace('\n', ' ').replaceAll("\\s+", " ").trim();
    }

    private static String clip(String text, int max) {
        if (!StringUtils.hasText(text)) return null;
        String s = flatten(text);
        if (s.length() <= max) return s;
        return s.substring(0, max) + "…";
    }
}
