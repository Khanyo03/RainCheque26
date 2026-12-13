package com.raincheque.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.Instant;

/**
 * Grants a VENUE_ADMIN (or ADMIN) user permission to manage one event, including ticket
 * scanning and check-in. ADMIN users can manage every event without an assignment.
 *
 * <p>Rows are removed by the database when the event or user is deleted ({@link OnDelete}),
 * so deleting an event through JPA needs no extra cleanup.
 */
@Entity
@Table(name = "event_admin_assignments",
        uniqueConstraints = @UniqueConstraint(name = "uk_event_admin_assignments_event_user",
                columnNames = {"event_id", "user_id"}),
        indexes = @Index(name = "idx_event_admin_assignments_user_id", columnList = "user_id"))
@Getter
@Setter
@NoArgsConstructor
public class EventAdminAssignment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "event_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Event event;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    /** ID of the user who created the assignment (null if that user was deleted). */
    @Column(name = "assigned_by")
    private Long assignedBy;

    @Column(name = "assigned_at", nullable = false)
    private Instant assignedAt;

    public EventAdminAssignment(Event event, User user, Long assignedBy, Instant assignedAt) {
        this.event = event;
        this.user = user;
        this.assignedBy = assignedBy;
        this.assignedAt = assignedAt;
    }
}
