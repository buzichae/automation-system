package com.rocket.portal.task.service;

import com.rocket.portal.course.entity.CourseAreaManager;
import com.rocket.portal.course.repository.CourseAreaManagerRepository;
import com.rocket.portal.task.dto.TaskPerson;
import com.rocket.portal.user.entity.AppUser;
import com.rocket.portal.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 할 일 응답의 assignees 를 만든다. 과정 여러 개를 한 번에 읽어 목록 화면에서도 쿼리가 늘지 않게 한다.
 * 기준은 {@link TaskAssignment} 와 같다: 그 과정·영역 담당자, 영역 없는 할 일은 과정 담당자 모두.
 * 담당자가 없는 영역이면 빈 목록 (20번).
 */
@Component
@RequiredArgsConstructor
public class TaskAssigneeReader {

    private final CourseAreaManagerRepository managers;
    private final AppUserRepository users;

    /** 읽어 둔 담당자에서 할 일 하나의 담당자를 고른다 */
    public interface Assignees {
        List<TaskPerson> of(long courseId, Long areaId);
    }

    public Assignees load(Collection<Long> courseIds) {
        if (courseIds.isEmpty()) {
            return (courseId, areaId) -> List.of();
        }
        Map<Long, List<CourseAreaManager>> byCourse = managers.findByCourseIdInOrderById(courseIds).stream()
                .collect(Collectors.groupingBy(CourseAreaManager::getCourseId));
        Map<Long, String> names = users.findAllById(byCourse.values().stream().flatMap(List::stream)
                        .map(CourseAreaManager::getUserId).filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(AppUser::getId, AppUser::getName));

        return (courseId, areaId) -> {
            // 같은 사람이 여러 영역 담당이면 한 번만 (영역 없는 할 일)
            Map<String, TaskPerson> people = new LinkedHashMap<>();
            for (CourseAreaManager m : byCourse.getOrDefault(courseId, List.of())) {
                if (areaId == null || m.getAreaId().equals(areaId)) {
                    people.putIfAbsent(m.getEmail(), new TaskPerson(m.getEmail(),
                            m.getUserId() == null ? null : names.get(m.getUserId())));
                }
            }
            return List.copyOf(people.values());
        };
    }

    /** 처리 기록의 사람 (ID → 이메일·이름) */
    public Function<Long, TaskPerson> people(Collection<Long> userIds) {
        Map<Long, TaskPerson> byId = users.findAllById(userIds.stream().filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(AppUser::getId, u -> new TaskPerson(u.getEmail(), u.getName())));
        return id -> id == null ? null : byId.get(id);
    }
}
