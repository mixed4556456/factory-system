package com.factory.system.production;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ProductionFeedbackRepository extends JpaRepository<ProductionFeedbackEntity, UUID> {

    @Query("SELECT COALESCE(SUM(f.quantity), 0) FROM ProductionFeedbackEntity f WHERE f.taskId = :taskId")
    int sumQuantityByTaskId(@Param("taskId") UUID taskId);

    /** R16 时间线：按时间序取该任务全部反馈事件。 */
    List<ProductionFeedbackEntity> findByTaskIdOrderByProducedAtAscIdAsc(UUID taskId);
}
