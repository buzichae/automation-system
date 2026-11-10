package com.rocket.portal.master.service;

import com.rocket.portal.master.dto.AreaResponse;
import com.rocket.portal.master.dto.BusinessResponse;
import com.rocket.portal.master.dto.OrgUnitResponse;
import com.rocket.portal.master.repository.AreaRepository;
import com.rocket.portal.master.repository.BusinessRepository;
import com.rocket.portal.master.repository.OrgUnitRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 기준 정보 목록 (01-auth.md). 로그인한 사용자 모두 볼 수 있고, 페이지 없이 순서(order)대로 전체를 준다.
 * 사용 안 함(active=false) 항목도 함께 준다 → 지난 과정의 이름 표시용. 고를 때 숨기는 것은 화면에서
 */
@Service
@RequiredArgsConstructor
public class MasterQueryService {

    private static final Sort BY_ORDER = Sort.by("sortOrder", "id");

    private final AreaRepository areas;
    private final BusinessRepository businesses;
    private final OrgUnitRepository orgUnits;

    @Transactional(readOnly = true)
    public List<AreaResponse> areas() {
        return areas.findAll(BY_ORDER).stream().map(AreaResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public List<BusinessResponse> businesses() {
        return businesses.findAll(BY_ORDER).stream().map(BusinessResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public List<OrgUnitResponse> orgUnits() {
        return orgUnits.findAll(BY_ORDER).stream().map(OrgUnitResponse::from).toList();
    }
}
