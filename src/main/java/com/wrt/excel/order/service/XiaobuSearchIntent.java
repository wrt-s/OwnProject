package com.wrt.excel.order.service;

import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 小布第一步检索：从用户原话里抽出模块、状态和关键词。
 * 只识别查询意图，不负责写库。
 */
public final class XiaobuSearchIntent {

    public static final String QUERY_TODOS = "query_todos";
    public static final String QUERY_ORDERS = "query_orders";
    public static final String QUERY_NOTES = "query_notes";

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

    public static Hit detect(String text) {
        String t = text == null ? "" : text.trim();
        if (!StringUtils.hasText(t)) return null;
        String compact = t.replaceAll("\\s+", "");

        boolean todos = looksLikeQueryTodos(compact);
        boolean orders = looksLikeQueryOrders(compact);
        boolean notes = looksLikeQueryNotes(compact);
        if (!todos && !orders && !notes) return null;

        String action;
        if (todos && !orders && !notes) {
            action = QUERY_TODOS;
        } else if (orders && !todos && !notes) {
            action = QUERY_ORDERS;
        } else if (notes && !todos && !orders) {
            action = QUERY_NOTES;
        } else if (todos) {
            action = QUERY_TODOS;
        } else if (orders) {
            action = QUERY_ORDERS;
        } else {
            action = QUERY_NOTES;
        }
        return new Hit(action, extractStatus(compact), extractKeyword(compact));
    }

    public static boolean isModuleSearch(String text) {
        return detect(text) != null;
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
                "看看有没有", "里面有哪些", "里边有哪些", "里头有哪些", "当中有哪些",
                "有哪些关于", "有没有关于", "有什么关于", "有关", "相关",
                "有没有", "有哪些", "有什么",
                "找一下", "查一下", "搜一下", "看一下", "问一下", "帮我看", "帮我查", "帮我找",
                "搜索", "查找", "查看", "看看", "查查", "找找", "查询",
                "里面", "里边", "里头", "当中", "之中",
                "关于", "请问", "我想", "帮我", "给我",
                "还要做什么", "有什么要做", "有哪些要做", "要做的事",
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
        if (s.equals("事") || s.equals("东西") || s.equals("内容") || s.equals("记录") || s.equals("事项")) {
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
}
