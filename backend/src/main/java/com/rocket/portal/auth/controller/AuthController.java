package com.rocket.portal.auth.controller;

import com.rocket.portal.auth.dto.LoginRequest;
import com.rocket.portal.auth.service.AuthService;
import com.rocket.portal.security.CurrentUser;
import com.rocket.portal.security.SessionUser;
import com.rocket.portal.user.dto.UserEnvelope;
import com.rocket.portal.user.service.UserProfileService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * 로그인·로그아웃·내 정보 (01-auth.md, F01).
 * 세션은 DB(spring_session)에 저장되고, 브라우저는 SESSION 쿠키만 가진다.
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final UserProfileService userProfileService;
    private final SecurityContextRepository securityContextRepository;
    private final Clock clock;

    /** 로그인 (시험용). 처음 보는 이메일이면 승인 대기 계정을 만들고 200 */
    @PostMapping("/auth/login")
    public ResponseEntity<UserEnvelope> login(@Valid @RequestBody LoginRequest body,
                                              HttpServletRequest request, HttpServletResponse response) {
        Long userId = authService.login(body.email(), body.password());

        // 세션 고정 공격 방지: 이미 세션이 있으면 ID 를 새로 발급
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                new SessionUser(userId, Instant.now(clock)), null, List.of()));
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);

        return ResponseEntity.ok(new UserEnvelope(userProfileService.profile(userId)));
    }

    /** 로그아웃: 세션 삭제 (SESSION 쿠키도 만료됨) */
    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        return ResponseEntity.noContent().build();
    }

    /** 내 정보 (승인 대기 계정도 호출 가능) */
    @GetMapping("/me")
    public ResponseEntity<UserEnvelope> me(@AuthenticationPrincipal CurrentUser user) {
        return ResponseEntity.ok(new UserEnvelope(userProfileService.profile(user.id())));
    }
}
