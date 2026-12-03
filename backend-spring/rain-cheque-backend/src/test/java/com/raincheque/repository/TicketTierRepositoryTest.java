package com.raincheque.repository;

import com.raincheque.RainChequeBackendApplication;
import com.raincheque.entity.Event;
import com.raincheque.entity.TicketTier;
import com.raincheque.entity.Venue;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.ContextConfiguration;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Validates the min-price JPQL against H2 (real PostgreSQL behaviour is identical for min/group by). */
@DataJpaTest
@ContextConfiguration(classes = RainChequeBackendApplication.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class TicketTierRepositoryTest {

    @Autowired
    private TestEntityManager em;
    @Autowired
    private TicketTierRepository repository;

    private Event event(Venue venue) {
        Event e = new Event();
        e.setTitle("E");
        e.setVenue(venue);
        e.setStartTime(LocalDateTime.of(2030, 1, 1, 18, 0));
        e.setEndTime(LocalDateTime.of(2030, 1, 1, 22, 0));
        return em.persist(e);
    }

    private void tier(Event e, String price, boolean active) {
        TicketTier t = new TicketTier();
        t.setEvent(e);
        t.setName("T" + price);
        t.setPrice(new BigDecimal(price));
        t.setTotalQuantity(10);
        t.setRemainingQuantity(10);
        t.setIsActive(active);
        em.persist(t);
    }

    @Test
    void returnsLowestActivePricePerEventAndSkipsEventsWithoutActiveTier() {
        Venue v = new Venue();
        v.setName("V");
        v.setAddress("A");
        v.setCity("C");
        v.setCountry("ZA");
        v.setCapacity(100);
        em.persist(v);

        Event a = event(v);
        Event b = event(v);
        Event c = event(v);
        tier(a, "50.00", true);
        tier(a, "20.00", true);
        tier(a, "5.00", false);
        tier(b, "7.00", false);
        em.flush();
        em.clear();

        Map<Long, BigDecimal> prices = repository.findMinActivePriceByEventIds(
                List.of(a.getId(), b.getId(), c.getId()));

        assertThat(prices).containsOnlyKeys(a.getId());
        assertThat(prices.get(a.getId())).isEqualByComparingTo("20.00");
        assertThat(repository.findMinActivePriceByEventIds(List.of())).isEmpty();
    }
}
