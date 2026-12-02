package com.microlift.repository;

import com.microlift.entity.UserToken;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserTokenRepository extends JpaRepository<UserToken, Long> {

    /** Locks the row, so a link clicked twice at once is used only once. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from UserToken t where t.tokenHash = :hash")
    Optional<UserToken> findByTokenHashForUpdate(@Param("hash") String hash);

    /** Makes every earlier link of this kind for the user stop working. */
    @Modifying
    @Query("update UserToken t set t.usedAt = :now where t.userId = :userId and t.purpose = :purpose and t.usedAt is null")
    int invalidateOpen(@Param("userId") Long userId, @Param("purpose") UserToken.Purpose purpose,
            @Param("now") Instant now);

    long countByUserIdAndPurposeAndCreatedAtAfter(Long userId, UserToken.Purpose purpose, Instant after);

    @Modifying
    @Query("delete from UserToken t where t.expiresAt < :cutoff")
    int deleteExpiredBefore(@Param("cutoff") Instant cutoff);
}
