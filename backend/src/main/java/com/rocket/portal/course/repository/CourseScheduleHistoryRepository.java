package com.rocket.portal.course.repository;

import com.rocket.portal.course.entity.CourseScheduleHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CourseScheduleHistoryRepository extends JpaRepository<CourseScheduleHistory, Long> {

    List<CourseScheduleHistory> findByCourseIdOrderById(Long courseId);
}
