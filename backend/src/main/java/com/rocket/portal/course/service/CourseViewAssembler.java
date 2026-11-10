package com.rocket.portal.course.service;

import com.rocket.portal.course.dto.CourseResponse;
import com.rocket.portal.course.dto.CourseResponse.Assignee;
import com.rocket.portal.course.entity.Course;
import com.rocket.portal.course.entity.CourseAreaManager;
import com.rocket.portal.course.entity.CourseStatus;
import com.rocket.portal.course.repository.CourseAreaManagerRepository;
import com.rocket.portal.master.entity.Area;
import com.rocket.portal.master.entity.Business;
import com.rocket.portal.master.entity.OrgUnit;
import com.rocket.portal.master.repository.AreaRepository;
import com.rocket.portal.master.repository.BusinessRepository;
import com.rocket.portal.master.repository.OrgUnitRepository;
import com.rocket.portal.user.entity.AppUser;
import com.rocket.portal.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 과정 → 관리용 응답 (README Course 객체). 목록 한 페이지를 쿼리 몇 번으로 만든다 (과정마다 따로 읽지 않음).
 * <p>
 * 경고 (05-admin-courses.md, 질의응답 13·20·29번). 목록의 「경고 있는 과정만」 조건({@link #WARNING_SQL})과 같아야 한다.
 * <pre>
 * UNASSIGNED_AREA:영역   그 과정에 그 영역 할 일이 있는데 담당자가 없음 (20번: 할 일은 생기지만 아무도 못 봄)
 * UNKNOWN_USER:이메일    시스템에 없는 이메일 (29번: 가입 승인되면 연결)
 * INACTIVE_USER:이메일   비활성 사용자가 담당자로 남음 (13번: 다른 담당자를 지정해야 함)
 * </pre>
 * TODO(추후 논의): UNASSIGNED_AREA 를 「할 일이 있는 영역」 기준으로, INACTIVE_USER 는 명세서에 없어 추가
 */
@Component
@RequiredArgsConstructor
public class CourseViewAssembler {

    /** 경고가 하나라도 있는 과정 (course 별칭 c). 아래 경고 계산과 같은 조건 */
    static final String WARNING_SQL = """
            (EXISTS (SELECT 1 FROM task t
                      WHERE t.course_id = c.id AND t.status <> 'OBSOLETE' AND t.area_id IS NOT NULL
                        AND NOT EXISTS (SELECT 1 FROM course_area_manager m
                                         WHERE m.course_id = c.id AND m.area_id = t.area_id))
             OR EXISTS (SELECT 1 FROM course_area_manager m LEFT JOIN app_user u ON u.id = m.user_id
                         WHERE m.course_id = c.id AND (m.user_id IS NULL OR u.status = 'INACTIVE')))""";

    private final CourseAreaManagerRepository managers;
    private final AreaRepository areas;
    private final BusinessRepository businesses;
    private final OrgUnitRepository orgUnits;
    private final AppUserRepository users;
    private final JdbcClient jdbc;
    private final Clock clock;

    public CourseResponse toResponse(Course course) {
        return toResponses(List.of(course)).getFirst();
    }

    public List<CourseResponse> toResponses(List<Course> list) {
        if (list.isEmpty()) {
            return List.of();
        }
        List<Long> ids = list.stream().map(Course::getId).toList();
        LocalDate today = LocalDate.now(clock);

        Map<Long, String> businessNames = businesses.findAll().stream()
                .collect(Collectors.toMap(Business::getId, Business::getName));
        Map<Long, String> orgUnitNames = orgUnits.findAll().stream()
                .collect(Collectors.toMap(OrgUnit::getId, OrgUnit::getName));
        List<Area> areaList = areas.findAll().stream()
                .sorted(Comparator.comparingInt(Area::getSortOrder).thenComparing(Area::getId)).toList();

        Map<Long, List<CourseAreaManager>> managersByCourse = managers.findByCourseIdInOrderById(ids).stream()
                .collect(Collectors.groupingBy(CourseAreaManager::getCourseId));
        Set<Long> userIds = managersByCourse.values().stream().flatMap(List::stream)
                .map(CourseAreaManager::getUserId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, AppUser> userById = users.findAllById(userIds).stream()
                .collect(Collectors.toMap(AppUser::getId, Function.identity()));

        Map<Long, Set<Long>> taskAreas = new HashMap<>();
        jdbc.sql("""
                        SELECT DISTINCT course_id, area_id FROM task
                         WHERE course_id IN (:ids) AND status <> 'OBSOLETE' AND area_id IS NOT NULL""")
                .param("ids", ids)
                .query((rs, n) -> taskAreas.computeIfAbsent(rs.getLong(1), k -> new HashSet<>()).add(rs.getLong(2)))
                .list();

        // 진행률: 마감이 지난 할 일 중 완료 비율. 상시 업무(마감 없음)·OBSOLETE 제외
        Map<Long, Integer> progress = new HashMap<>();
        jdbc.sql("""
                        SELECT course_id,
                               count(*) AS total,
                               count(*) FILTER (WHERE status = 'DONE') AS done
                          FROM task
                         WHERE course_id IN (:ids) AND status <> 'OBSOLETE'
                           AND due_date IS NOT NULL AND due_date < :today
                         GROUP BY course_id""")
                .param("ids", ids).param("today", today)
                .query((rs, n) -> progress.put(rs.getLong("course_id"),
                        (int) (rs.getLong("done") * 100 / rs.getLong("total"))))
                .list();

        List<CourseResponse> result = new ArrayList<>(list.size());
        for (Course c : list) {
            List<CourseAreaManager> ms = managersByCourse.getOrDefault(c.getId(), List.of());
            Set<Long> areasWithTasks = taskAreas.getOrDefault(c.getId(), Set.of());

            Map<String, List<Assignee>> assignees = new LinkedHashMap<>();
            List<String> unassigned = new ArrayList<>();
            List<String> userWarnings = new ArrayList<>();
            for (Area area : areaList) {
                List<CourseAreaManager> inArea = ms.stream().filter(m -> m.getAreaId().equals(area.getId())).toList();
                if (!area.isActive() && inArea.isEmpty()) {
                    continue;   // 사용 안 하는 영역은 담당자가 남아 있을 때만 보여 준다
                }
                List<Assignee> people = new ArrayList<>();
                for (CourseAreaManager m : inArea) {
                    AppUser u = m.getUserId() == null ? null : userById.get(m.getUserId());
                    people.add(new Assignee(m.getEmail(), u == null ? null : u.getName(), u != null));
                    if (u == null) {
                        userWarnings.add("UNKNOWN_USER:" + m.getEmail());
                    } else if (u.isInactive()) {
                        userWarnings.add("INACTIVE_USER:" + m.getEmail());
                    }
                }
                assignees.put(area.getName(), people);
                if (inArea.isEmpty() && areasWithTasks.contains(area.getId())) {
                    unassigned.add("UNASSIGNED_AREA:" + area.getName());
                }
            }
            List<String> warnings = new ArrayList<>(unassigned);
            warnings.addAll(userWarnings.stream().distinct().toList());

            result.add(new CourseResponse(c.getId(), c.getExternalKey(), businessNames.get(c.getBusinessId()),
                    c.getName(), c.getStartDate(), c.getEndDate(), c.getCapacity(), c.getLengthType(),
                    c.getOrgUnitId() == null ? null : orgUnitNames.get(c.getOrgUnitId()),
                    CourseStatus.of(c.getStartDate(), c.getEndDate(), today),
                    progress.getOrDefault(c.getId(), 0), assignees, warnings));
        }
        return result;
    }
}
