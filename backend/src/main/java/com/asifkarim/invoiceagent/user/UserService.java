package com.asifkarim.invoiceagent.user;

import com.asifkarim.invoiceagent.audit.AuditActorType;
import com.asifkarim.invoiceagent.audit.AuditService;
import com.asifkarim.invoiceagent.auth.RefreshToken;
import com.asifkarim.invoiceagent.auth.RefreshTokenRepository;
import com.asifkarim.invoiceagent.common.ApiException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final AuditService auditService;

    public UserService(
        UserRepository userRepository,
        RefreshTokenRepository refreshTokenRepository,
        AuditService auditService
    ) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<UserDto> listUsers(int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        return userRepository
            .findAll(PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt")))
            .stream()
            .map(UserDto::from)
            .toList();
    }

    @Transactional(readOnly = true)
    public UserDto getProfile(String userId) {
        User user = userRepository.findById(userId)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "User not found."));
        return UserDto.from(user);
    }

    @Transactional
    public UserDto updateUser(String targetUserId, UpdateUserRequest request, String actorId, String ipAddress) {
        if (targetUserId.equals(actorId)) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "SELF_MODIFICATION_NOT_ALLOWED",
                "You cannot change your own role or active status."
            );
        }
        if (request.role() == null && request.isActive() == null) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "VALIDATION_ERROR",
                "At least one of role or isActive must be provided."
            );
        }

        User target = userRepository.findById(targetUserId)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "User not found."));

        Map<String, Object> changes = new HashMap<>();
        if (request.role() != null && request.role() != target.getRole()) {
            changes.put("oldRole", target.getRole().name());
            changes.put("newRole", request.role().name());
            target.setRole(request.role());
        }
        if (request.isActive() != null && request.isActive() != target.isActive()) {
            changes.put("oldActive", target.isActive());
            changes.put("newActive", request.isActive());
            target.setActive(request.isActive());
            if (!request.isActive()) {
                Instant now = Instant.now();
                List<RefreshToken> activeTokens = refreshTokenRepository.findAllByUserIdAndRevokedAtIsNull(target.getId());
                for (RefreshToken token : activeTokens) {
                    token.setRevokedAt(now);
                }
                refreshTokenRepository.saveAll(activeTokens);
            }
        }

        target = userRepository.save(target);

        if (changes.containsKey("newRole")) {
            auditService.record(
                AuditActorType.USER,
                actorId,
                "ROLE_CHANGED",
                "user",
                target.getId(),
                Map.of("oldRole", changes.get("oldRole"), "newRole", changes.get("newRole")),
                ipAddress
            );
        }
        if (changes.containsKey("newActive")) {
            auditService.record(
                AuditActorType.USER,
                actorId,
                "USER_STATUS_CHANGED",
                "user",
                target.getId(),
                Map.of("oldActive", changes.get("oldActive"), "newActive", changes.get("newActive")),
                ipAddress
            );
        }

        return UserDto.from(target);
    }
}
