package it.eventhub.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "conferences")
@PrimaryKeyJoinColumn(name = "event_id")
@DiscriminatorValue("CONFERENCE")
@Getter @Setter @NoArgsConstructor
public class Conference extends Event {

    @Column(columnDefinition = "text")
    private String speakers;

    @Column(columnDefinition = "text")
    private String agenda;
}
