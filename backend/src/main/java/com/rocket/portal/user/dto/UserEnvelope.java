package com.rocket.portal.user.dto;

/** 로그인·내 정보 응답 { "user": { ... } } (01-auth.md) */
public record UserEnvelope(UserResponse user) {
}
