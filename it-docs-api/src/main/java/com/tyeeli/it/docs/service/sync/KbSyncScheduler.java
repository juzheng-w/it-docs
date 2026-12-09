package com.tyeeli.it.docs.service.sync;

import com.tyeeli.it.docs.service.KbSyncService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每分钟看一次哪些同步源到了间隔。真正打开页面的逻辑在 KbSyncService 里，手动同步走同一段。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KbSyncScheduler {

    private final KbSyncService kbSyncService;

    @Scheduled(fixedDelay = 60000, initialDelay = 60000)
    public void tick() {
        try {
            kbSyncService.runDue();
        } catch (Exception e) {
            // 表还没建、或数据库暂时不可用时，下一分钟再试，不要把进程打掉
            log.warn("知识库定时同步检查失败：{}", e.getMessage());
        }
    }
}
