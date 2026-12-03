package com.raincheque.repository;

import com.raincheque.entity.TicketTier;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Repository
public interface TicketTierRepository extends JpaRepository<TicketTier, Long> {

    /** Row of {@link #findMinActivePriceRows}: {@code [eventId (Long), minPrice (BigDecimal)]}. */
    @Query("select t.event.id, min(t.price) from TicketTier t "
            + "where t.event.id in :eventIds and t.isActive = true group by t.event.id")
    List<Object[]> findMinActivePriceRows(@Param("eventIds") Collection<Long> eventIds);

    /**
     * Lowest active-tier price per event, in one query. Events without an active tier are absent
     * from the result. "Active" is {@code is_active = true}, the same rule the event details
     * response uses; sales windows are deliberately not considered.
     */
    default Map<Long, BigDecimal> findMinActivePriceByEventIds(Collection<Long> eventIds) {
        Map<Long, BigDecimal> result = new HashMap<>();
        if (eventIds == null || eventIds.isEmpty()) {
            return result;
        }
        for (Object[] row : findMinActivePriceRows(eventIds)) {
            result.put((Long) row[0], (BigDecimal) row[1]);
        }
        return result;
    }
}
