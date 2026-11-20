package com.rocket.portal.master.service;

import com.rocket.portal.master.dto.AreaResponse;
import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.master.dto.BusinessResponse;
import com.rocket.portal.master.dto.HolidayResponse;
import com.rocket.portal.master.dto.OrgUnitResponse;
import com.rocket.portal.master.repository.AreaRepository;
import com.rocket.portal.master.repository.BusinessRepository;
import com.rocket.portal.master.repository.HolidayRepository;
import com.rocket.portal.master.repository.OrgUnitRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import com.rocket.portal.common.time.AllowedDates;
import java.time.LocalDate;
import java.util.List;

/**
 * 기준 정보 목록 (01-auth.md). 로그인한 사용자 모두 볼 수 있고, 페이지 없이 순서(order)대로 전체를 준다.
 * 사용 안 함(active=false) 항목도 함께 준다 → 지난 과정의 이름 표시용. 고를 때 숨기는 것은 화면에서
 */
@Service
@RequiredArgsConstructor
public class MasterQueryService {

    private static final Sort BY_ORDER = Sort.by("sortOrder", "id");
    /** 조회할 수 있는 연도 범위 (잘못 넣은 값 막기). 서버가 받는 날짜 범위와 같음 */
    private static final int MIN_YEAR = AllowedDates.MIN_YEAR;
    private static final int MAX_YEAR = AllowedDates.MAX_YEAR;

    private final AreaRepository areas;
    private final BusinessRepository businesses;
    private final OrgUnitRepository orgUnits;
    private final HolidayRepository holidays;
    private final Clock clock;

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

    /**
     * 그해 쉬는 날 (공휴일·회사 휴무일), 날짜순. 마감 계산과 같은 holiday 표를 그대로 보여준다.
     *
     * @param year 없으면 올해 (KST)
     */
    @Transactional(readOnly = true)
    public List<HolidayResponse> holidays(Integer year) {
        int y = year != null ? year : LocalDate.now(clock).getYear();
        if (y < MIN_YEAR || y > MAX_YEAR) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                    "year 는 " + MIN_YEAR + "~" + MAX_YEAR + " 사이여야 합니다.");
        }
        return holidays.findByHolidayDateBetweenOrderByHolidayDateAscIdAsc(LocalDate.of(y, 1, 1),
                        LocalDate.of(y, 12, 31))
                .stream().map(HolidayResponse::from).toList();
    }
}
