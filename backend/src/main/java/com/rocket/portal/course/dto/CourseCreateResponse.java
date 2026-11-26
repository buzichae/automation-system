package com.rocket.portal.course.dto;

/** 과정 등록 결과. createdTasks = 템플릿대로 만든 할 일 수 (월 주기는 주기마다) */
public record CourseCreateResponse(CourseResponse course, int createdTasks) {
}
