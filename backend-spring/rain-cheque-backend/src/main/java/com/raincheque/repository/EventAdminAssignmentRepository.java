package com.raincheque.repository;

import com.raincheque.entity.Event;
import com.raincheque.entity.EventAdminAssignment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface EventAdminAssignmentRepository extends JpaRepository<EventAdminAssignment, Long> {

    boolean existsByEventIdAndUserId(Long eventId, Long userId);

    @Query("SELECT a FROM EventAdminAssignment a JOIN FETCH a.user WHERE a.event.id = :eventId ORDER BY a.assignedAt ASC")
    List<EventAdminAssignment> findByEventIdWithUser(@Param("eventId") Long eventId);

    @Query(value = "SELECT a.event FROM EventAdminAssignment a WHERE a.user.id = :userId",
           countQuery = "SELECT COUNT(a) FROM EventAdminAssignment a WHERE a.user.id = :userId")
    Page<Event> findEventsByUserId(@Param("userId") Long userId, Pageable pageable);

    @Modifying
    @Query("DELETE FROM EventAdminAssignment a WHERE a.event.id = :eventId AND a.user.id = :userId")
    int deleteByEventIdAndUserId(@Param("eventId") Long eventId, @Param("userId") Long userId);
}
