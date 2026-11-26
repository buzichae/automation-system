package com.rocket.portal.task.dto;

/** 할 일의 담당자·처리자. 시스템에 없는 담당자 이메일이면 name 은 null */
public record TaskPerson(String email, String name) {
}
