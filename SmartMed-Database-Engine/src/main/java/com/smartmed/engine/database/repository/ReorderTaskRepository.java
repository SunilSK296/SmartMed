package com.smartmed.engine.database.repository;

import com.smartmed.restock.ReorderTask;
import com.smartmed.restock.TaskStatus;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface ReorderTaskRepository extends MongoRepository<ReorderTask, String> {
    List<ReorderTask> findByStatus(TaskStatus status);
    List<ReorderTask> findByStatusIn(Collection<TaskStatus> statuses);
    Optional<ReorderTask> findFirstByMedicineIdAndStatusIn(String medicineId, Collection<TaskStatus> statuses);
    Optional<ReorderTask> findFirstByMedicineIdAndStatusOrderByDecidedAtDesc(String medicineId, TaskStatus status);
    List<ReorderTask> findByPurchaseOrderId(String purchaseOrderId);
    long countByStatus(TaskStatus status);
}
