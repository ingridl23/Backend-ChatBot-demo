package com.chat.demo.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.chat.demo.model.LlmProviderCredential;

public interface LlmProviderCredentialRepository extends JpaRepository<LlmProviderCredential, Long> {

    Optional<LlmProviderCredential> findByProviderId(String providerId);
}
