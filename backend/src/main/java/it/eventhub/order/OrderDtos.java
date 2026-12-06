package it.eventhub.order;

import it.eventhub.domain.Event;
import it.eventhub.domain.Order;
import it.eventhub.domain.Ticket;
import it.eventhub.domain.TicketRepository.SalesSummary;
import it.eventhub.domain.User;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class OrderDtos {

    private OrderDtos() {
    }

    /** Body of POST /api/orders. holderName is optional: default is the buyer's full name. */
    public record OrderRequest(
            @NotEmpty @Size(max = 20) List<@Valid @NotNull OrderItem> items,
            @Size(max = 200) String holderName) {
    }

    public record OrderItem(@NotNull Long ticketTypeId, @NotNull @Min(1) @Max(10) Integer quantity) {
    }

    /** One ticket, with the event it is for. Used inside an order and by GET /api/tickets/mine. */
    public record TicketDto(Long id, String code, String holderName, BigDecimal price,
                            Long ticketTypeId, String ticketTypeName,
                            Long eventId, String eventTitle, Instant eventStartAt,
                            Long orderId, Order.Status orderStatus) {

        public static TicketDto from(Ticket t) {
            Event e = t.getTicketType().getEvent();
            return new TicketDto(t.getId(), t.getCode(), t.getHolderName(), t.getPrice(),
                    t.getTicketType().getId(), t.getTicketType().getName(),
                    e.getId(), e.getTitle(), e.getStartAt(),
                    t.getOrder().getId(), t.getOrder().getStatus());
        }
    }

    public record OrderDto(Long id, Order.Status status, BigDecimal total, String currency, Instant createdAt,
                           String buyerName, List<TicketDto> tickets) {

        public static OrderDto from(Order o) {
            User u = o.getUser();
            return new OrderDto(o.getId(), o.getStatus(), o.getTotal(), o.getCurrency(), o.getCreatedAt(),
                    u.getFirstName() + " " + u.getLastName(),
                    o.getTickets().stream().map(TicketDto::from).toList());
        }
    }

    /** Only PAID orders count. Full statistics come later. */
    public record SalesDto(long ticketsSold, BigDecimal revenue, String currency) {

        public static SalesDto from(SalesSummary s, String currency) {
            return new SalesDto(s.getTicketsSold(), s.getRevenue(), currency);
        }
    }
}
