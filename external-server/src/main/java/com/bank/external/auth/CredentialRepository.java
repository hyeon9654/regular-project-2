package com.bank.external.auth;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CredentialRepository extends JpaRepository<CredentialEntity, Long> {
    // 아이디 이미 있으면 true
    boolean existsByLoginId(String loginId);
}
