package com.wrt.excel.order.service;

import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 小布检索意图：从用户原话里抽出一个或多个模块、状态和关键词。
 * 只识别查询意图，不负责写库。第二步支持一句话组合多个已有查询，并用会话记忆衔接追问。
 */
public final class XiaobuSearchIntent {

    public static final String QUERY_TODOS = "query_todos";
    public static final String QUERY_ORDERS = "query_orders";

    public static final String QUERY_NOTES = "query_notes";
    public static final String QUERY_CHECKIN = "query_checkin";
    public static final String QUERY_ACHIEVEMENTS = "query_achievements";
    public static final String QUERY_COINS = "query_coins";
    public static final String ANNI_COUNTDOWN = "anni_countdown";
    public static final String QUERY_PARTNER = "query_partner";

    public static final class Hit {
        public final String action;
        public final String status;
        public final String keyword;

        public Hit(String action, String status, String keyword) {
            this.action = action;
            this.status = blankToNull(status);
            this.keyword = blankToNull(keyword);
        }
    }

    private XiaobuSearchIntent() {}

    /** 单模块（兼容旧调用）：多个模块同时出现时优先待办、再订单、再其它。 */
    public static Hit detect(String text) {
        List<Hit> all = detectAll(text);
        if (all == null || all.isEmpty()) return null;
        for (String preferred : List.of(QUERY_TODOS, QUERY_ORDERS, QUERY_NOTES,
                QUERY_CHECKIN, QUERY_ACHIEVEMENTS, QUERY_COINS, ANNI_COUNTDOWN, QUERY_PARTNER)) {
            for (Hit hit : all) {
                if (hit != null && preferred.equals(hit.action)) return hit;
            }
        }
        return all.get(0);
    }

    /**
     * 一句话里识别出的全部查询模块，按出现顺序排列。
     * 例如「今天有什么待办和未完成订单」会同时得到待办、订单两条。
     */
    public static List<Hit> detectAll(String text) {
        String t = text == null ? "" : text.trim();
        if (!StringUtils.hasText(t)) return List.of();
        String compact = t.replaceAll("\\s+", "");

        List<String> segments = splitQuerySegments(compact);
        List<Seg> segs = new ArrayList<>();
        for (String seg : segments) {
            if (!StringUtils.hasText(seg)) continue;
            segs.add(parseSegment(seg));
        }
        fillMissingStatus(segs);

        List<Hit> hits = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (Seg seg : segs) {
            if (seg.actions.isEmpty()) continue;
            for (String action : seg.actions) {
                if (seen.contains(action)) continue;
                seen.add(action);
                hits.add(new Hit(action, seg.status, seg.keyword));
            }
        }
        return hits;
    }

    /**
     * 先按原话识别模块；若没有点名模块、但像在追问上一轮，则沿用会话里最近一次查询。
     */
    public static List<Hit> resolve(String text, Collection<String> lastActions,
                                    String lastStatus, String lastKeyword) {
        List<Hit> hits = detectAll(text);
        if (!hits.isEmpty()) return hits;
        if (lastActions == null || lastActions.isEmpty()) return List.of();
        if (!looksLikeFollowUp(text)) return List.of();

        String compact = text == null ? "" : text.trim().replaceAll("\\s+", "");
        String status = extractStatus(compact);
        String keyword = extractKeyword(compact);
        if (!StringUtils.hasText(status)) status = lastStatus;
        // 追问未另给关键词时，沿用上一轮（「那未完成的呢」仍对着刚问过的「买菜」）
        if (!StringUtils.hasText(keyword)) keyword = lastKeyword;

        List<Hit> out = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (String action : lastActions) {
            if (!isReadQueryAction(action) || seen.contains(action)) continue;
            seen.add(action);
            out.add(new Hit(action, status, keyword));
        }
        return out;
    }

    public static boolean isModuleSearch(String text) {
        return !detectAll(text).isEmpty();
    }

    public static boolean isReadQueryAction(String action) {
        if (!StringUtils.hasText(action)) return false;
        return QUERY_TODOS.equals(action) || QUERY_ORDERS.equals(action) || QUERY_NOTES.equals(action)
                || QUERY_CHECKIN.equals(action) || QUERY_ACHIEVEMENTS.equals(action)
                || QUERY_COINS.equals(action) || ANNI_COUNTDOWN.equals(action)
                || QUERY_PARTNER.equals(action);
    }

    public static boolean looksLikeFollowUp(String text) {
        String t = text == null ? "" : text.trim();
        if (!StringUtils.hasText(t)) return false;
        String compact = t.replaceAll("\\s+", "");
        if (!detectAll(t).isEmpty()) return false;
        if (looksLikeCreateNote(compact)) return false;
        if (containsAny(compact,
                "刚才那些", "刚才那个", "刚才查的", "刚才说的", "刚才问的", "刚才的",
                "刚刚那些", "刚刚那个", "刚刚查的", "刚刚说的", "刚刚的",
                "上面那些", "上面那个", "那些呢", "那个呢", "这些呢",
                "还有呢", "还有吗", "还有哪些", "再说一遍", "再看一眼", "再查一下",
                "同样的", "一样的", "接着查", "继续查", "继续看")) {
            return true;
        }
        if (compact.startsWith("那") && compact.length() <= 16) {
            if (extractStatus(compact) != null
                    || compact.contains("呢") || compact.contains("吗")
                    || compact.equals("那") || compact.equals("那么") || compact.equals("那好")) {
                return true;
            }
        }
        return compact.length() <= 12 && extractStatus(compact) != null;
    }

    static boolean looksLikeQueryTodos(String compact) {
        if (!StringUtils.hasText(compact)) return false;
        String[] keys = {
                "待办事项", "代办事项", "待办列表", "代办列表",
                "待办里", "代办里", "待办中", "代办中", "待办里面", "代办里面",
                "待办", "代办",
                "还要做什么", "有什么要做", "有哪些要做", "要做的事", "待办有哪些"
        };
        for (String k : keys) {
            if (compact.contains(k)) return true;
        }
        return "todo".equalsIgnoreCase(compact) || "todos".equalsIgnoreCase(compact);
    }

    static boolean looksLikeQueryOrders(String compact) {
        if (!StringUtils.hasText(compact)) return false;
        String[] keys = {
                "我的订单", "查订单", "查一下订单", "看看订单", "查看订单", "最近订单",
                "订单列表", "订单近况", "有哪些订单", "有什么订单", "未完成订单",
                "进行中的订单", "历史订单", "点单记录", "订单记录", "订单怎么样", "订单情况",
                "订单里面", "订单里边", "订单里头", "订单里", "订单中", "订单有没有", "订单有哪些"
        };
        for (String k : keys) {
            if (compact.contains(k)) return true;
        }
        if (compact.equals("订单") || compact.equals("查下订单")
                || compact.startsWith("订单呢") || compact.startsWith("订单怎么样")) {
            return true;
        }
        // 「买过花吗」这类：未点名待办/记事本时，按订单查
        if (!compact.contains("待办") && !compact.contains("代办")
                && !compact.contains("记事") && !compact.contains("备忘") && !compact.contains("笔记")) {
            if (compact.contains("买过") || compact.contains("点过") || compact.contains("下过单")
                    || compact.contains("有没有点过") || compact.contains("有没有买过")) {
                return true;
            }
        }
        return false;
    }

    static boolean looksLikeQueryNotes(String compact) {
        if (!StringUtils.hasText(compact)) return false;
        if (looksLikeCreateNote(compact)) return false;
        String[] keys = {
                "记事本里面", "记事本里边", "记事本里头", "记事本里", "记事本中",
                "看看记事本", "查看记事本", "查记事本", "查一下记事本", "找一下记事本",
                "找记事本", "搜索记事本", "记事本有没有", "记事本有哪些", "我的记事本", "记事本列表",
                "笔记里", "笔记中", "笔记里面", "备忘里", "备忘录里", "小本本里",
                "看看笔记", "查看笔记", "查笔记"
        };
        for (String k : keys) {
            if (compact.contains(k)) return true;
        }
        return compact.equals("记事本") || compact.equals("笔记") || compact.equals("小本本")
                || compact.equals("看看记事本") || compact.equals("备忘录");
    }

    static boolean looksLikeCreateNote(String compact) {
        if (!StringUtils.hasText(compact)) return false;
        return compact.startsWith("记一下") || compact.startsWith("记条")
                || compact.startsWith("帮我记") || compact.startsWith("帮我写条备忘")
                || compact.startsWith("帮我写个备忘") || compact.contains("写条备忘")
                || compact.contains("写个备忘") || compact.contains("记一条备忘")
                || compact.startsWith("备忘：") || compact.startsWith("备忘:")
                || compact.startsWith("记事本：") || compact.startsWith("记事本:");
    }

    static boolean looksLikeQueryCheckin(String compact) {
        if (!StringUtils.hasText(compact)) return false;
        String[] keys = {
                "签到", "打卡", "连续签到", "今日签到", "今天签到", "有没有签",
                "签了吗", "签到了吗", "签到状态", "签到情况", "补签"
        };
        for (String k : keys) {
            if (compact.contains(k)) return true;
        }
        return false;
    }

    static boolean looksLikeQueryAchievements(String compact) {
        if (!StringUtils.hasText(compact)) return false;
        String[] keys = {
                "成就", "徽章", "解锁了哪些", "成就进度", "我的成就", "成就列表",
                "成就概览", "有哪些成就", "查看成就"
        };
        for (String k : keys) {
            if (compact.contains(k)) return true;
        }
        return false;
    }

    static boolean looksLikeQueryCoins(String compact) {
        if (!StringUtils.hasText(compact)) return false;
        return compact.contains("爱心币") || compact.contains("余额") || compact.contains("多少币")
                || compact.contains("还有多少币") || compact.contains("币还剩") || compact.contains("查币")
                || compact.equals("币") || compact.contains("我的币");
    }

    static boolean looksLikeAnniCountdown(String compact) {
        if (!StringUtils.hasText(compact)) return false;
        if (compact.contains("纪念日") || compact.contains("下一个纪念日")) return true;
        return compact.contains("周年") && (compact.contains("还有") || compact.contains("几天") || compact.contains("多久"));
    }

    static boolean looksLikeAskPartnerName(String compact) {
        if (!StringUtils.hasText(compact)) return false;
        return containsAny(compact,
                "对方叫什么", "对方叫啥", "另一半叫", "对象叫什么", "对象叫啥",
                "伴侣叫", "他叫什么", "她叫什么", "他叫啥", "她叫啥",
                "对方的名字", "他的名字", "她的名字", "对方名字", "另一半的名字");
    }

    static String extractAnniKeyword(String text) {
        if (!StringUtils.hasText(text)) return null;
        String keyword = text;
        for (String strip : List.of("下一个", "最近的", "最近", "查询", "看看", "问一下",
                "还有几天", "纪念日", "倒计时", "是什么时候", "？", "?")) {
            keyword = keyword.replace(strip, "");
        }
        keyword = keyword.trim();
        if (StringUtils.hasText(keyword) && keyword.length() <= 20) {
            return keyword;
        }
        return null;
    }

    static String extractStatus(String compact) {
        if (!StringUtils.hasText(compact)) return null;
        if (containsAny(compact, "还没有完成", "还没完成", "未完成的", "未完成",
                "没有完成", "没完成", "进行中的", "进行中", "还没做完", "还没做",
                "待完成", "没做完", "未做完")) {
            return "pending";
        }
        if (containsAny(compact, "已取消的", "已取消", "取消的", "取消了")) {
            return "cancelled";
        }
        if (containsAny(compact, "待接单的", "待接单", "还没接")) {
            return "received";
        }
        if (containsAny(compact, "制作中的", "制作中", "正在做", "在做了")) {
            return "cooking";
        }
        if (containsAny(compact, "待取餐的", "待取餐", "做好了")) {
            return "ready";
        }
        if (containsAny(compact, "已经完成的", "已经完成", "已完成的", "已完成",
                "完成了的", "做完的", "已做完", "做过的")) {
            return "completed";
        }
        if (containsAny(compact, "全部待办", "所有待办", "全部订单", "所有订单",
                "全部记事本", "所有记事本", "全部的", "所有的", "全部", "所有")) {
            return "all";
        }
        return null;
    }

    static String extractKeyword(String compact) {
        if (!StringUtils.hasText(compact)) return null;
        String s = compact;
        String[] strips = {
                "还没有完成", "还没完成", "已经完成的", "已经完成", "已完成的", "已完成",
                "未完成的", "未完成", "完成了的", "做完的", "已做完", "做过的",
                "进行中的", "进行中", "还没做完", "还没做", "待完成", "没做完", "未做完",
                "没有完成", "没完成", "已取消的", "已取消", "取消的", "取消了",
                "待接单的", "待接单", "制作中的", "制作中", "待取餐的", "待取餐",
                "还没接", "正在做", "在做了", "做好了",
                "全部待办", "所有待办", "全部订单", "所有订单", "全部记事本", "所有记事本",
                "全部的", "所有的", "全部", "所有",
                "待办事项", "代办事项", "待办列表", "代办列表", "待办", "代办",
                "历史订单", "点单记录", "订单记录", "订单列表", "我的订单",
                "订单里面", "订单里边", "订单里头", "订单里", "订单中", "订单",
                "记事本里面", "记事本里边", "记事本里头", "记事本里", "记事本中", "记事本",
                "备忘录里", "备忘录", "小本本里", "小本本", "笔记里", "笔记中", "笔记", "备忘里", "备忘",
                "连续签到", "今日签到", "今天签到", "签到状态", "签到情况", "签到了吗", "签了吗",
                "有没有签", "补签", "签到", "打卡",
                "成就进度", "成就列表", "成就概览", "我的成就", "有哪些成就", "查看成就",
                "解锁了哪些", "成就", "徽章",
                "还有多少币", "多少币", "币还剩", "爱心币", "我的币", "查币", "余额",
                "下一个纪念日", "纪念日", "倒计时",
                "对方叫什么", "对方叫啥", "另一半叫", "对象叫什么", "对象叫啥",
                "他叫什么", "她叫什么", "他叫啥", "她叫啥", "对方的名字", "他的名字", "她的名字",
                "对方名字", "另一半的名字", "伴侣叫",
                "看看有没有", "里面有哪些", "里边有哪些", "里头有哪些", "当中有哪些",
                "有哪些关于", "有没有关于", "有什么关于", "有关", "相关",
                "有没有", "有哪些", "有什么",
                "找一下", "查一下", "搜一下", "看一下", "问一下", "帮我看", "帮我查", "帮我找",
                "搜索", "查找", "查看", "看看", "查查", "找找", "查询",
                "里面", "里边", "里头", "当中", "之中",
                "关于", "请问", "我想", "帮我", "给我",
                "还要做什么", "有什么要做", "有哪些要做", "要做的事",
                "今天", "今日", "今儿", "现在", "这会儿", "这会", "目前", "当天",
                "是哪些", "是什么", "哪些", "什么"
        };
        for (String w : strips) {
            s = s.replace(w, "");
        }
        String[] particles = {
                "的", "吗", "呢", "呀", "啊", "么", "嘛", "吧", "里", "中",
                "和", "与", "及", "在", "我", "你", "一下", "下",
                "？", "?", "！", "!", "。", "，", ",", "、", "：", ":", "；", ";",
                "…", "—", "-", "～", "~"
        };
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String p : particles) {
                if (s.startsWith(p)) {
                    s = s.substring(p.length());
                    changed = true;
                }
                if (s.endsWith(p)) {
                    s = s.substring(0, s.length() - p.length());
                    changed = true;
                }
            }
        }
        s = s.trim();
        if (!StringUtils.hasText(s)) return null;
        if (s.equals("事") || s.equals("东西") || s.equals("内容") || s.equals("记录") || s.equals("事项")
                || s.equals("币") || s.equals("周年")) {
            return null;
        }
        return s;
    }

    public static boolean containsIgnoreCase(String haystack, String needle) {
        if (!StringUtils.hasText(haystack) || !StringUtils.hasText(needle)) return false;
        return haystack.toLowerCase(Locale.ROOT).contains(needle.toLowerCase(Locale.ROOT));
    }

    public static boolean isCompletedTodo(String status) {
        if (!StringUtils.hasText(status)) return false;
        String st = status.trim();
        return "completed".equalsIgnoreCase(st) || "done".equalsIgnoreCase(st);
    }

    /**
     * 待办：completed / pending(含 in_progress) / all。
     * 无关键词且未点名状态时，默认只看未完成。
     */
    public static boolean todoStatusMatches(String itemStatus, String filter, boolean hasKeyword) {
        boolean completed = isCompletedTodo(itemStatus);
        if (!StringUtils.hasText(filter)) {
            return hasKeyword || !completed;
        }
        return switch (filter) {
            case "completed" -> completed;
            case "pending" -> !completed;
            case "all" -> true;
            default -> true;
        };
    }

    public static boolean orderStatusMatches(String orderStatus, String filter) {
        String st = orderStatus == null ? "" : orderStatus.trim().toLowerCase(Locale.ROOT);
        if (!StringUtils.hasText(filter) || "all".equals(filter)) return true;
        return switch (filter) {
            case "completed" -> "completed".equals(st);
            case "cancelled" -> "cancelled".equals(st) || "canceled".equals(st);
            case "pending" -> !("completed".equals(st) || "cancelled".equals(st) || "canceled".equals(st));
            case "received" -> "pending".equals(st) || "confirmed".equals(st) || "received".equals(st);
            case "cooking" -> "cooking".equals(st) || "preparing".equals(st);
            case "ready" -> "ready".equals(st) || "delivered".equals(st);
            default -> filter.equalsIgnoreCase(st);
        };
    }

    public static String todoStatusLabel(String status) {
        if (!StringUtils.hasText(status)) return "待完成";
        String st = status.trim().toLowerCase(Locale.ROOT);
        return switch (st) {
            case "completed", "done" -> "已完成";
            case "in_progress", "doing" -> "进行中";
            default -> "待完成";
        };
    }

    public static Map<String, Object> toMetaMap(Hit hit) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (hit == null || !StringUtils.hasText(hit.action)) return out;
        out.put("action", hit.action);
        if (hit.status != null) out.put("status", hit.status);
        if (hit.keyword != null) out.put("keyword", hit.keyword);
        return out;
    }

    public static String sectionTitle(String action) {
        if (!StringUtils.hasText(action)) return "查询";
        return switch (action) {
            case QUERY_TODOS -> "待办";
            case QUERY_ORDERS -> "订单";
            case QUERY_NOTES -> "记事本";
            case QUERY_CHECKIN -> "签到";
            case QUERY_ACHIEVEMENTS -> "成就";
            case QUERY_COINS -> "爱心币";
            case ANNI_COUNTDOWN -> "纪念日";
            case QUERY_PARTNER -> "对方";
            default -> "查询";
        };
    }

    private static List<String> splitQuerySegments(String compact) {
        if (!StringUtils.hasText(compact)) return List.of();
        String[] raw = compact.split("还有|以及|另外再|另外也|另外");
        List<String> parts = new ArrayList<>();
        for (String r : raw) {
            if (!StringUtils.hasText(r)) continue;
            String[] andParts = r.split("和");
            if (andParts.length == 1) {
                parts.add(r);
            } else {
                for (String p : andParts) {
                    if (StringUtils.hasText(p)) parts.add(p);
                }
            }
        }
        if (parts.isEmpty()) return List.of(compact);
        return parts;
    }

    private static Seg parseSegment(String compact) {
        Seg seg = new Seg();
        if (looksLikeQueryTodos(compact)) seg.actions.add(QUERY_TODOS);
        if (looksLikeQueryOrders(compact)) seg.actions.add(QUERY_ORDERS);
        if (looksLikeQueryNotes(compact)) seg.actions.add(QUERY_NOTES);
        if (looksLikeQueryCheckin(compact)) seg.actions.add(QUERY_CHECKIN);
        if (looksLikeQueryAchievements(compact)) seg.actions.add(QUERY_ACHIEVEMENTS);
        if (looksLikeQueryCoins(compact)) seg.actions.add(QUERY_COINS);
        if (looksLikeAnniCountdown(compact)) seg.actions.add(ANNI_COUNTDOWN);
        if (looksLikeAskPartnerName(compact)) seg.actions.add(QUERY_PARTNER);
        seg.status = extractStatus(compact);
        if (seg.actions.contains(ANNI_COUNTDOWN) && seg.actions.size() == 1) {
            seg.keyword = extractAnniKeyword(compact);
        } else {
            seg.keyword = extractKeyword(compact);
        }
        return seg;
    }

    private static void fillMissingStatus(List<Seg> segs) {
        if (segs == null || segs.size() <= 1) return;
        for (int i = 0; i < segs.size(); i++) {
            Seg seg = segs.get(i);
            if (seg.status != null || seg.actions.isEmpty()) continue;
            String inherited = null;
            for (int j = i - 1; j >= 0; j--) {
                if (segs.get(j).status != null) {
                    inherited = segs.get(j).status;
                    break;
                }
            }
            if (inherited == null) {
                for (int j = i + 1; j < segs.size(); j++) {
                    if (segs.get(j).status != null) {
                        inherited = segs.get(j).status;
                        break;
                    }
                }
            }
            if (inherited != null) {
                // 仅当本段自己没写状态时，沿用同一句里邻近分句的状态（「未完成的待办和订单」）
                // 「待办和未完成订单」里待办保持默认（不向前抢「未完成」），避免把「今天有什么待办」也收成强制 pending 以外的其它状态。
                boolean ownClauseFirst = i == 0;
                if (!ownClauseFirst || "pending".equals(inherited) || "all".equals(inherited)
                        || "completed".equals(inherited)) {
                    if (!ownClauseFirst) {
                        seg.status = inherited;
                    }
                }
            }
        }
    }

    private static boolean containsAny(String compact, String... keys) {
        for (String k : keys) {
            if (compact.contains(k)) return true;
        }
        return false;
    }

    private static String blankToNull(String s) {
        if (!StringUtils.hasText(s)) return null;
        return s.trim();
    }

    private static final class Seg {
        final List<String> actions = new ArrayList<>();
        String status;
        String keyword;
    }
}
