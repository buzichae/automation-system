package com.rocket.portal.template.repository;

import com.rocket.portal.template.entity.TaskTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface TaskTemplateRepository extends JpaRepository<TaskTemplate, Long> {

    List<TaskTemplate> findByBusinessIdOrderBySortOrderAscIdAsc(Long businessId);

    List<TaskTemplate> findByBusinessIdAndActiveTrueOrderBySortOrderAscIdAsc(Long businessId);

    boolean existsByBusinessIdAndTemplateKey(Long businessId, String templateKey);

    @Query("SELECT COALESCE(MAX(t.sortOrder), 0) FROM TaskTemplate t WHERE t.businessId = :businessId")
    int maxSortOrder(Long businessId);
}
