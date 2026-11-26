package com.rocket.portal.course.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 과정의 영역별 담당자 (course_area_manager). 한 영역에 여러 명 가능 (공동 담당).
 * <p>
 * 할 일에는 담당자 칸이 없다. 이 표의 담당자가 그 과정·영역의 할 일을 보고 처리한다 →
 * 담당자를 바꾸면 미완료 할 일은 자동으로 새 담당자에게 넘어가고, 완료 기록(completion_log)은 그대로 남는다 (질의응답 19번).
 * <p>
 * 시스템에 없는 이메일도 그대로 저장하고 user_id 는 비워 둔다. 그 사람이 가입 승인되면 연결된다 (29번).
 */
@Entity
@Table(name = "course_area_manager")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CourseAreaManager {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "course_id", nullable = false)
    private Long courseId;

    @Column(name = "area_id", nullable = false)
    private Long areaId;

    /** 소문자 이메일 */
    @Column(name = "email", nullable = false)
    private String email;

    /** 시스템에 있는 사용자면 연결, 없으면 null */
    @Column(name = "user_id")
    private Long userId;

    public static CourseAreaManager create(long courseId, long areaId, String email, Long userId) {
        CourseAreaManager m = new CourseAreaManager();
        m.courseId = courseId;
        m.areaId = areaId;
        m.email = email;
        m.userId = userId;
        return m;
    }
}
