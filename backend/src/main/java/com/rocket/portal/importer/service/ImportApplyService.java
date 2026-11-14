package com.rocket.portal.importer.service;

import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.importer.dto.ImportApplyResponse;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.RolePolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * POST /api/admin/imports/{jobId}/apply: 작업 종류를 보고 과정 가져오기·설정 가져오기로 나눈다.
 * 과정(COURSE)은 05-admin-courses.md, 템플릿·목록·설정(TEMPLATE · LIST · SETTING)은 08-admin-system.md
 */
@Service
@RequiredArgsConstructor
public class ImportApplyService {

    private final ImportJobStore store;
    private final CourseImportService courseImportService;
    private final ConfigImportService configImportService;

    @Transactional
    public ImportApplyResponse apply(CurrentUser user, long jobId) {
        RolePolicy.requireAdmin(user);   // 작업이 있는지 알려 주기 전에 권한부터
        String type = store.jobType(jobId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "가져오기 작업을 찾을 수 없습니다."));
        if (ImportJobStore.TYPE_COURSE.equals(type)) {
            return courseImportService.apply(user, jobId);
        }
        return configImportService.apply(user, jobId, type);
    }
}
