package com.factory.system.order;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

public interface SequenceCounterRepository extends JpaRepository<SequenceCounterEntity, String> {

    /** 悲观行锁：并发建单时串行取号（A20 并发口径，真实 PG 生效）。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<SequenceCounterEntity> findWithLockByName(String name);
}
