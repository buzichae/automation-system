package com.rocket.portal.course.repository;

import com.rocket.portal.course.entity.CourseAreaManager;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface CourseAreaManagerRepository extends JpaRepository<CourseAreaManager, Long> {

    List<CourseAreaManager> findByCourseIdOrderById(Long courseId);

    /** 목록 화면용 한 번에 읽기 */
    List<CourseAreaManager> findByCourseIdInOrderById(Collection<Long> courseIds);
}
