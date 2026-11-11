package com.wrt.excel.order.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 纪念日提醒定时任务（Asia/Shanghai）。
 * 每分钟整点检查：提前 N 天 + 设定时刻 → Server酱 + App 站内通知 + WeChat MP（若配置）。
 */
@Slf4j
@Component
public class AnniversaryReminderScheduler {

    @Autowired
    private AnniversaryService anniversaryService;

    @Scheduled(cron = "0 * * * * ?", zone = "Asia/Shanghai")
    public void tick() {
        try {
            anniversaryService.processDueReminders();
        } catch (Exception e) {
            log.error("Anniversary reminder scheduler failed: {}", e.getMessage(), e);
        }
    }
}
