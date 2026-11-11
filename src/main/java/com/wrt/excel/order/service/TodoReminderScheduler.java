package com.wrt.excel.order.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 待办提醒定时任务（Asia/Shanghai）。
 * 每分钟检查：截止日提前 N 天 + 设定时刻 → Server酱 + App 站内通知 + WeChat MP（若配置）。
 */
@Slf4j
@Component
public class TodoReminderScheduler {

    @Autowired
    private TodoService todoService;

    @Scheduled(cron = "0 * * * * ?", zone = "Asia/Shanghai")
    public void tick() {
        try {
            todoService.processDueReminders();
        } catch (Exception e) {
            log.error("Todo reminder scheduler failed: {}", e.getMessage(), e);
        }
    }
}
