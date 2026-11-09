package com.rocket.portal.course.repository;

import com.rocket.portal.course.entity.Course;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface CourseRepository extends JpaRepository<Course, Long> {

    /** 외부 키는 시스템 전체에서 유일 (보관된 과정 포함) */
    Optional<Course> findByExternalKey(String externalKey);

    /** 이 사업의 보관되지 않은 과정 */
    List<Course> findByBusinessIdAndDeletedAtIsNullOrderById(Long businessId);

    /** 이 사업의 보관되지 않았고 아직 끝나지 않은 과정 (종료일 >= 기준일) */
    List<Course> findByBusinessIdAndDeletedAtIsNullAndEndDateGreaterThanEqualOrderById(Long businessId, LocalDate date);
}
