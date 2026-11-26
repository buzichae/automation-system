package com.rocket.portal.admin.dto;

import java.util.List;

/**
 * 관리자 설정 (08-admin-system.md GET·PATCH /api/admin/settings).
 * 비밀값(웹훅 주소)은 주지 않고 설정 여부만 알려 준다.
 *
 * @param authMode      로그인 방식 (AUTH_MODE, 읽기 전용)
 * @param alertChannel  알림 채널 DISCORD · SLACK (ALERT_CHANNEL, 읽기 전용)
 * @param alertSendTime 하루 1회 알림 시각 "HH:mm" (KST)
 * @param timezone      시간대 (읽기 전용)
 */
public record SettingResponse(String authMode, List<String> allowedDomains, String alertChannel,
                              boolean webhookConfigured, String alertSendTime, int dueSoonBusinessDays,
                              String timezone, Integer questionLogRetentionDays) {
}
