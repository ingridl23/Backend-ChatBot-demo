package com.chat.demo.repository;
import com.chat.demo.model.PasswordResetToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import java.time.Instant;
import java.util.Optional;
public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken,Long>{

	Optional <PasswordResetToken> findByTokenAndUsedFalse(String token);
	

    /** Limpia tokens vencidos o ya usados (se puede llamar con un cron o al arrancar). */
	
	@Modifying
	@Query("DELETE FROM PasswordResetToken t WHERE t.expiresAt < :now OR t.used = true")
	 int deleteExpiredOrUsed(Instant now);
	
}
