package com.rocket.portal.task.repository;

import com.rocket.portal.task.entity.Task;
import com.rocket.portal.task.entity.TaskStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TaskRepository extends JpaRepository<Task, Long> {

    /** 과정의 살아 있는 할 일 (OBSOLETE 제외) */
    List<Task> findByCourseIdAndStatusNot(Long courseId, TaskStatus status);
}
