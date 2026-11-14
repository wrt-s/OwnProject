package com.wrt.excel.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.wrt.excel.order.entity.TodoItem;
import com.wrt.excel.order.mapper.TodoItemMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

/**
 * 待办事项服务
 */
@Slf4j
@Service
public class TodoService {

    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    public static final LocalTime DEFAULT_REMINDER_TIME = LocalTime.of(9, 0);

    @Autowired
    private TodoItemMapper todoItemMapper;

    @Autowired
    private ServerChanService serverChanService;

    @Autowired
    private AppNotifyService appNotifyService;

    @Autowired
    private WechatMpService wechatMpService;

    public TodoItem getById(Long id) {
        return todoItemMapper.selectById(id);
    }

    public void addTodo(TodoItem todoItem) {
        if (todoItem.getStatus() == null) {
            todoItem.setStatus("pending");
        }
        if (todoItem.getPriority() == null) {
            todoItem.setPriority("medium");
        }
        normalizeReminderFields(todoItem, null);
        todoItem.setLastReminderSentAt(null);
        todoItemMapper.insert(todoItem);
        log.info("添加待办事项: {}", todoItem.getTitle());
    }

    public void updateTodo(TodoItem todoItem) {
        TodoItem existing = todoItem.getId() != null ? todoItemMapper.selectById(todoItem.getId()) : null;
        normalizeReminderFields(todoItem, existing);
        boolean settingsChanged = existing == null || !reminderSettingsUnchanged(existing, todoItem);
        // 不让客户端直接改去重字段
        todoItem.setLastReminderSentAt(null);
        todoItemMapper.updateById(todoItem);
        if (settingsChanged) {
            todoItemMapper.update(null, new LambdaUpdateWrapper<TodoItem>()
                    .eq(TodoItem::getId, todoItem.getId())
                    .set(TodoItem::getLastReminderSentAt, null));
        } else if (existing != null) {
            todoItemMapper.update(null, new LambdaUpdateWrapper<TodoItem>()
                    .eq(TodoItem::getId, todoItem.getId())
                    .set(TodoItem::getLastReminderSentAt, existing.getLastReminderSentAt()));
        }
        log.info("更新待办事项: {}", todoItem.getId());
    }

    public void deleteTodo(Long id) {
        todoItemMapper.deleteById(id);
        log.info("删除待办事项: {}", id);
    }

    public List<TodoItem> getUserTodos(Long familyId) {
        return listTodos(familyId, null, null, null);
    }

    public List<TodoItem> getTodosByStatus(Long familyId, String status) {
        return listTodos(familyId, status, null, null);
    }

    /**
     * 家庭待办列表：可选状态、关键词（标题/内容/备注/负责人）、排序。
     * sort: default（截止时间 → 提醒时间 → 创建时间）、due、reminder、created、completed。
     */
    public List<TodoItem> listTodos(Long familyId, String status, String keyword, String sort) {
        LambdaQueryWrapper<TodoItem> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(TodoItem::getFamilyId, familyId);
        if (status != null && !status.isBlank() && !"all".equalsIgnoreCase(status)) {
            String st = status.trim();
            if ("done".equalsIgnoreCase(st)) {
                st = "completed";
            }
            wrapper.eq(TodoItem::getStatus, st);
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(TodoItem::getTitle, kw)
                    .or().like(TodoItem::getDescription, kw)
                    .or().like(TodoItem::getAssignee, kw));
        }
        String sortKey = sort == null ? "default" : sort.trim().toLowerCase();
        switch (sortKey) {
            case "due" -> wrapper.orderByAsc(TodoItem::getDueDate)
                    .orderByDesc(TodoItem::getCreatedAt);
            case "reminder" -> wrapper.orderByAsc(TodoItem::getReminderTime)
                    .orderByAsc(TodoItem::getDueDate)
                    .orderByDesc(TodoItem::getCreatedAt);
            case "created" -> wrapper.orderByDesc(TodoItem::getCreatedAt);
            case "completed" -> wrapper.orderByDesc(TodoItem::getCompletedAt)
                    .orderByDesc(TodoItem::getCreatedAt);
            default -> wrapper.orderByAsc(TodoItem::getDueDate)
                    .orderByAsc(TodoItem::getReminderTime)
                    .orderByDesc(TodoItem::getCreatedAt);
        }
        return todoItemMapper.selectList(wrapper);
    }

    public List<TodoItem> getTodosByAssignee(Long familyId, String assignee) {
        LambdaQueryWrapper<TodoItem> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(TodoItem::getFamilyId, familyId)
               .eq(TodoItem::getAssignee, assignee)
               .orderByAsc(TodoItem::getDueDate)
               .orderByAsc(TodoItem::getReminderTime)
               .orderByDesc(TodoItem::getCreatedAt);
        return todoItemMapper.selectList(wrapper);
    }

    public void completeTodo(Long id) {
        TodoItem todoItem = todoItemMapper.selectById(id);
        if (todoItem != null) {
            todoItemMapper.update(null, new LambdaUpdateWrapper<TodoItem>()
                    .eq(TodoItem::getId, id)
                    .set(TodoItem::getStatus, "completed")
                    .set(TodoItem::getCompletedAt, LocalDateTime.now(ZONE)));
            log.info("完成待办事项: {}", id);
        }
    }

    public void reopenTodo(Long id) {
        TodoItem todoItem = todoItemMapper.selectById(id);
        if (todoItem != null) {
            todoItemMapper.update(null, new LambdaUpdateWrapper<TodoItem>()
                    .eq(TodoItem::getId, id)
                    .set(TodoItem::getStatus, "pending")
                    .set(TodoItem::getCompletedAt, null));
            log.info("重新打开待办事项: {}", id);
        }
    }

    public long countTodosByStatus(Long familyId, String status) {
        LambdaQueryWrapper<TodoItem> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(TodoItem::getFamilyId, familyId)
               .eq(TodoItem::getStatus, status);
        return todoItemMapper.selectCount(wrapper);
    }

    /**
     * 距离截止日期还有几天；无截止日期或已过期返回 null / 负值由调用方处理。
     */
    public Integer getDaysUntilDue(TodoItem todo) {
        if (todo == null || todo.getDueDate() == null) {
            return null;
        }
        LocalDate today = LocalDate.now(ZONE);
        return (int) ChronoUnit.DAYS.between(today, todo.getDueDate());
    }

    /**
     * 每分钟由定时任务调用：到「截止日提前 N 天」且到点则推送一次（同日去重）。
     */
    public int processDueReminders() {
        LocalDateTime now = LocalDateTime.now(ZONE);
        LocalDate today = now.toLocalDate();
        LocalTime clock = now.toLocalTime().withSecond(0).withNano(0);

        LambdaQueryWrapper<TodoItem> wrapper = new LambdaQueryWrapper<>();
        wrapper.ne(TodoItem::getStatus, "completed")
               .isNotNull(TodoItem::getDueDate)
               .and(w -> w.isNull(TodoItem::getReminderEnabled)
                       .or()
                       .ne(TodoItem::getReminderEnabled, 0));
        List<TodoItem> list = todoItemMapper.selectList(wrapper);
        int sent = 0;
        for (TodoItem t : list) {
            try {
                if (t.getReminderDays() == null || t.getDueDate() == null) {
                    continue;
                }
                if (t.getReminderEnabled() != null && t.getReminderEnabled() == 0) {
                    continue;
                }
                LocalTime want = t.getReminderTime() != null ? t.getReminderTime() : DEFAULT_REMINDER_TIME;
                if (want.getHour() != clock.getHour() || want.getMinute() != clock.getMinute()) {
                    continue;
                }
                Integer daysUntil = getDaysUntilDue(t);
                if (daysUntil == null || daysUntil < 0) {
                    continue;
                }
                if (daysUntil != t.getReminderDays()) {
                    continue;
                }
                if (t.getLastReminderSentAt() != null
                        && t.getLastReminderSentAt().toLocalDate().equals(today)) {
                    continue;
                }
                if (fireReminder(t, daysUntil, now)) {
                    sent++;
                }
            } catch (Exception e) {
                log.error("待办提醒处理失败 id={}: {}", t.getId(), e.getMessage());
            }
        }
        if (sent > 0) {
            log.info("待办提醒本轮发送 {} 条", sent);
        }
        return sent;
    }

    /**
     * 手动触发一条提醒（测试用）；不要求刚好到期。已完成则拒绝。
     */
    public boolean sendReminder(Long id) {
        TodoItem todoItem = todoItemMapper.selectById(id);
        if (todoItem == null) {
            log.warn("待办事项不存在: {}", id);
            return false;
        }
        if ("completed".equals(todoItem.getStatus())) {
            log.warn("待办事项已完成，无需提醒: {}", id);
            return false;
        }
        Integer daysUntil = getDaysUntilDue(todoItem);
        if (daysUntil == null) {
            daysUntil = 0;
        }
        return fireReminder(todoItem, daysUntil, LocalDateTime.now(ZONE));
    }

    private boolean fireReminder(TodoItem t, int daysUntil, LocalDateTime now) {
        String title = t.getTitle() != null ? t.getTitle() : "待办";
        String dueDateStr = t.getDueDate() != null ? t.getDueDate().toString() : "未设置";
        boolean sc = serverChanService.sendTodoReminder(
                title, t.getAssignee(), dueDateStr, t.getPriority(), daysUntil);
        try {
            wechatMpService.notifyTodo(title, dueDateStr, daysUntil, t.getPriority(), t.getDescription());
        } catch (Exception e) {
            log.warn("WeChat todo notify failed (ignored): {}", e.getMessage());
        }
        try {
            String nTitle = daysUntil == 0
                    ? ("📋 今天截止「" + title + "」")
                    : ("📋 「" + title + "」还有 " + daysUntil + " 天截止");
            String body = "截止 " + dueDateStr
                    + (t.getAssignee() != null && !t.getAssignee().isBlank()
                    ? (" · " + t.getAssignee().trim()) : "");
            if (t.getDescription() != null && !t.getDescription().isBlank()) {
                body = body + " · " + t.getDescription().trim();
            }
            if (body.length() > 200) {
                body = body.substring(0, 199) + "…";
            }
            appNotifyService.notifyTodo(t.getFamilyId(), nTitle, body, String.valueOf(t.getId()));
        } catch (Exception e) {
            log.warn("AppNotify todo failed (ignored): {}", e.getMessage());
        }
        todoItemMapper.update(null, new LambdaUpdateWrapper<TodoItem>()
                .eq(TodoItem::getId, t.getId())
                .set(TodoItem::getLastReminderSentAt, now)
                .set(TodoItem::getReminderStatus, "sent"));
        log.info("待办提醒已发送 id={} title={} daysUntil={} serverChan={}", t.getId(), title, daysUntil, sc);
        return true;
    }

    private void normalizeReminderFields(TodoItem todo, TodoItem existing) {
        if (todo.getReminderEnabled() == null) {
            todo.setReminderEnabled(existing != null && existing.getReminderEnabled() != null
                    ? existing.getReminderEnabled() : 0);
        }
        if (todo.getReminderDays() == null) {
            todo.setReminderDays(existing != null && existing.getReminderDays() != null
                    ? existing.getReminderDays() : 1);
        }
        if (todo.getReminderDays() < 0) {
            todo.setReminderDays(0);
        }
        if (todo.getReminderDays() > 365) {
            todo.setReminderDays(365);
        }
        if (todo.getReminderTime() == null) {
            todo.setReminderTime(existing != null && existing.getReminderTime() != null
                    ? existing.getReminderTime() : DEFAULT_REMINDER_TIME);
        } else {
            todo.setReminderTime(todo.getReminderTime().withSecond(0).withNano(0));
        }
    }

    private boolean reminderSettingsUnchanged(TodoItem existing, TodoItem next) {
        return Objects.equals(existing.getReminderEnabled(), next.getReminderEnabled())
                && Objects.equals(existing.getReminderDays(), next.getReminderDays())
                && Objects.equals(
                    existing.getReminderTime() != null ? existing.getReminderTime().withSecond(0).withNano(0) : null,
                    next.getReminderTime() != null ? next.getReminderTime().withSecond(0).withNano(0) : null)
                && Objects.equals(existing.getDueDate(), next.getDueDate());
    }
}
