package it.eventhub.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

@Entity
@Table(name = "tickets")
@Getter @Setter @NoArgsConstructor
public class Ticket {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id")
    private Order order;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ticket_type_id")
    private TicketType ticketType;

    @Column(nullable = false, unique = true, length = 64)
    private String code;

    @Column(name = "holder_name", nullable = false, length = 200)
    private String holderName;

    /** Price paid, copied from the ticket type when the order is created (see V3__ticket_price.sql). */
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;
}
