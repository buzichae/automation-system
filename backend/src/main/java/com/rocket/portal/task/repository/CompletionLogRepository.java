package com.rocket.portal.task.repository;

import com.rocket.portal.task.entity.CompletionLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CompletionLogRepository extends JpaRepository<CompletionLog, Long> {

    /** 최신 기록부터 */
    List<CompletionLog> findByTaskIdOrderByActedAtDescIdDesc(Long taskId);
}
