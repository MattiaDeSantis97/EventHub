package it.eventhub.domain;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;

// Runs against the real Postgres (Flyway-migrated); each test rolls back.
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class EventPersistenceTest {

    @Autowired TestEntityManager em;
    @Autowired EventRepository events;
    @Autowired RoleRepository roles;

    @Test
    void persistsConcertWithRelationsAndReadsItBackPolymorphically() {
        assertThat(roles.findAll()).extracting(Role::getName)
                .containsExactlyInAnyOrder(Role.Name.USER, Role.Name.ORGANIZER, Role.Name.ADMIN);

        User organizer = new User();
        organizer.setEmail("org-test@eventhub.it");
        organizer.setPasswordHash("x");
        organizer.setFirstName("Mario");
        organizer.setLastName("Rossi");
        organizer.getRoles().addAll(roles.findAll());
        em.persist(organizer);

        Venue venue = new Venue();
        venue.setName("Arena");
        venue.setAddress("Piazza Bra 1");
        venue.setCity("Verona");
        venue.setCountry("Italia");
        em.persist(venue);

        Category category = new Category();
        category.setName("Musica-test");
        em.persist(category);

        Concert concert = new Concert();
        concert.setTitle("Live");
        concert.setStartAt(Instant.now().plus(1, ChronoUnit.DAYS));
        concert.setEndAt(Instant.now().plus(2, ChronoUnit.DAYS));
        concert.setBasePrice(new BigDecimal("49.90"));
        concert.setVenue(venue);
        concert.setCategory(category);
        concert.setOrganizer(organizer);
        concert.setArtist("Vasco");
        Long id = em.persistAndFlush(concert).getId();
        em.clear();

        Event loaded = events.findById(id).orElseThrow();
        assertThat(loaded).isInstanceOf(Concert.class);
        assertThat(((Concert) loaded).getArtist()).isEqualTo("Vasco");
        assertThat(loaded.getStatus()).isEqualTo(Event.Status.DRAFT);
        assertThat(loaded.getVenue().getCity()).isEqualTo("Verona");
        assertThat(loaded.getCategory().getName()).isEqualTo("Musica-test");
        assertThat(loaded.getOrganizer().getRoles()).hasSize(3);
    }
}
