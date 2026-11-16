package com.rocket.portal.master.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * 쉬는 날 (holiday): 공휴일·대체공휴일(API)과 회사 휴무일(MANUAL). 토·일은 계산기가 따로 본다.
 * 회사 휴무일은 관리자가 추가·삭제한다 (POST·DELETE /api/admin/holidays). 공휴일(API) 동기화는 아직 없음.
 */
@Entity
@Table(name = "holiday")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Holiday {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "holiday_date", nullable = false)
    private LocalDate holidayDate;

    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false)
    private HolidaySource source;

    @Column(name = "created_at", insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    /** 회사 휴무일 (관리자 수동 추가) */
    public static Holiday manual(LocalDate date, String name) {
        Holiday h = new Holiday();
        h.holidayDate = date;
        h.name = name;
        h.source = HolidaySource.MANUAL;
        return h;
    }

    /** 공휴일 (공공데이터포털 특일 정보 API 갱신) */
    public static Holiday fromApi(LocalDate date, String name) {
        Holiday h = new Holiday();
        h.holidayDate = date;
        h.name = name;
        h.source = HolidaySource.API;
        return h;
    }

    /** API 갱신에서 이름이 바뀐 공휴일 (마감 당김 사유에 쓰임) */
    public void rename(String name) {
        this.name = name;
    }
}
