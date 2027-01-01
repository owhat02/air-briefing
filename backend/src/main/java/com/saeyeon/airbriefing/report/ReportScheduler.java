package com.saeyeon.airbriefing.report;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** 테스트에서는 report.worker.enabled=false로 끄고 processNext()를 직접 부른다. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "report.worker.enabled", havingValue = "true", matchIfMissing = true)
public class ReportScheduler {
    private final ReportWorker worker;

    public ReportScheduler(ReportWorker worker) {
        this.worker = worker;
    }

    /** 폴링이 시작되기 전에 끝나야 방금 가져간 작업을 되돌리는 일이 없다. */
    @PostConstruct
    void recover() {
        worker.requeueInterrupted();
    }

    @Scheduled(fixedDelayString = "${report.worker.delay-ms:1000}")
    void poll() {
        while (worker.processNext()) {
            // 밀린 작업을 모두 처리한다
        }
    }
}
