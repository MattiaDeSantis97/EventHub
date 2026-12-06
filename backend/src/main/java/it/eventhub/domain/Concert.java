package it.eventhub.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "concerts")
@PrimaryKeyJoinColumn(name = "event_id")
@DiscriminatorValue("CONCERT")
@Getter @Setter @NoArgsConstructor
public class Concert extends Event {

    @Column(nullable = false, length = 200)
    private String artist;

    @Column(length = 100)
    private String genre;
}
