package com.affiliateos.backend.tracking.infrastructure;

import com.affiliateos.backend.tracking.domain.DataSyncState;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DataSyncStateRepository extends Repository<DataSyncState, UUID> {

    DataSyncState save(DataSyncState state);

    DataSyncState saveAndFlush(DataSyncState state);

    Optional<DataSyncState> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    Optional<DataSyncState> findByWorkspaceIdAndTrafficSourceAccountId(UUID workspaceId, UUID trafficSourceAccountId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from DataSyncState s where s.workspaceId = :workspaceId "
            + "and s.trafficSourceAccountId = :trafficSourceAccountId")
    Optional<DataSyncState> findForUpdateByAccount(UUID workspaceId, UUID trafficSourceAccountId);

    boolean existsByWorkspaceIdAndTrafficSourceAccountId(UUID workspaceId, UUID trafficSourceAccountId);

    List<DataSyncState> findAllByWorkspaceIdOrderByUpdatedAtAsc(UUID workspaceId);
}
