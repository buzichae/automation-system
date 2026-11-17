package com.rocket.portal.auth.service;

import com.rocket.portal.common.exception.BusinessException;
import com.rocket.portal.common.exception.ErrorCode;
import com.rocket.portal.user.entity.AppUser;
import com.rocket.portal.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Locale;

/**
 * 로그인 판정 (F01). 세션 만들기는 컨트롤러가 이 결과로 한다.
 * <pre>
 * 1. 로그인 방식(AuthProvider)으로 본인 확인       실패 → 401 INVALID_CREDENTIALS
 * 2. 허용 도메인 확인                              실패 → 403 DOMAIN_NOT_ALLOWED
 * 3. 처음 보는 이메일이면 승인 대기(PENDING) 계정 생성 후 성공 (01-auth.md, 질의응답 12번)
 * 4. 비활성(INACTIVE) 계정                         → 403 ACCOUNT_INACTIVE (세션 만들지 않음)
 * 5. 마지막 로그인 시각 기록
 * </pre>
 * 본인 확인을 먼저 해서, 비밀번호 없이 계정 존재·상태를 알아낼 수 없게 한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final ObjectProvider<AuthProvider> authProvider;
    private final LoginDomainPolicy domainPolicy;
    private final AppUserRepository users;
    private final Clock clock;

    /** @return 로그인한 사용자 ID (승인 대기 포함) */
    @Transactional
    public Long login(String rawEmail, String password) {
        AuthProvider provider = authProvider.getIfAvailable();
        if (provider == null) {
            // TODO(확인 필요): 시험용 로그인이 꺼진 경우의 응답 코드. 명세서에 없어 403 FORBIDDEN 으로 둠
            throw new BusinessException(ErrorCode.FORBIDDEN, "시험용 로그인이 꺼져 있습니다. (AUTH_MODE=test 일 때만 사용)");
        }
        String email = normalize(rawEmail);
        AuthProvider.VerifiedIdentity identity = provider.verify(email, password);

        if (!domainPolicy.isAllowed(identity.email())) {
            throw new BusinessException(ErrorCode.DOMAIN_NOT_ALLOWED);
        }

        AppUser user = users.findByEmail(identity.email()).orElseGet(() -> createPending(identity));
        if (user.isInactive()) {
            throw new BusinessException(ErrorCode.ACCOUNT_INACTIVE);
        }
        user.recordLogin(OffsetDateTime.now(clock));
        return user.getId();
    }

    /**
     * 승인 대기 계정 만들기.
     * 로그인으로는 이름을 알 수 없어(Google 로그인도 이메일만 저장) 이메일 @ 앞부분을 임시 이름으로 두고,
     * 승인할 때 리더·관리자가 이름을 입력한다 (운영 측 답변 11/16)
     */
    private AppUser createPending(AuthProvider.VerifiedIdentity identity) {
        String name = identity.displayName() != null && !identity.displayName().isBlank()
                ? identity.displayName()
                : identity.email().substring(0, identity.email().indexOf('@'));
        // 같은 이메일로 동시에 처음 로그인하면 이메일 유니크 제약으로 한쪽이 실패한다 (다시 로그인하면 됨)
        AppUser created = users.saveAndFlush(AppUser.createPending(identity.email(), name));
        log.info("승인 대기 계정 생성: id={}", created.getId());
        return created;
    }

    static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }
}
