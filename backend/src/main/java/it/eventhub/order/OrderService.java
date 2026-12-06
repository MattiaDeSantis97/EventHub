package it.eventhub.order;

import it.eventhub.auth.UserService;
import it.eventhub.domain.Event;
import it.eventhub.domain.EventRepository;
import it.eventhub.domain.Order;
import it.eventhub.domain.OrderRepository;
import it.eventhub.domain.Ticket;
import it.eventhub.domain.TicketRepository;
import it.eventhub.domain.TicketType;
import it.eventhub.domain.TicketTypeRepository;
import it.eventhub.domain.User;
import it.eventhub.event.EventService;
import it.eventhub.order.OrderDtos.OrderDto;
import it.eventhub.order.OrderDtos.OrderItem;
import it.eventhub.order.OrderDtos.OrderRequest;
import it.eventhub.order.OrderDtos.SalesDto;
import it.eventhub.order.OrderDtos.TicketDto;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OrderService {

    static final int MAX_PER_TICKET_TYPE = 10;
    static final Duration CANCEL_DEADLINE = Duration.ofHours(24);

    private final OrderRepository orders;
    private final TicketRepository tickets;
    private final TicketTypeRepository ticketTypes;
    private final EventRepository events;
    private final UserService userService;
    private final EventService eventService;

    /**
     * Buys tickets. Everything runs in ONE transaction: if any check fails, nothing is saved.
     * Overselling is impossible because each ticket type row is locked (SELECT ... FOR UPDATE) before
     * reading quantity_sold: a second buyer of the same type waits here until the first one commits.
     */
    @Transactional
    public OrderDto create(OrderRequest req, String email) {
        User buyer = userService.getByEmail(email);

        // Same ticket type twice in the body -> add the quantities. TreeMap = sorted by id: every order
        // locks the rows in the same order, so two orders can never wait for each other forever (deadlock).
        Map<Long, Integer> wanted = new TreeMap<>();
        for (OrderItem item : req.items()) {
            wanted.merge(item.ticketTypeId(), item.quantity(), Integer::sum);
        }

        Order order = new Order();
        order.setUser(buyer);
        // Payment is simulated: there is no payment provider, so the order is PAID as soon as it is created.
        order.setStatus(Order.Status.PAID);
        String holder = req.holderName() != null && !req.holderName().isBlank()
                ? req.holderName().trim() : buyer.getFirstName() + " " + buyer.getLastName();
        BigDecimal total = BigDecimal.ZERO;
        String currency = null;

        for (Map.Entry<Long, Integer> entry : wanted.entrySet()) {
            int qty = entry.getValue();
            if (qty > MAX_PER_TICKET_TYPE) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "At most " + MAX_PER_TICKET_TYPE + " tickets per ticket type");
            }
            TicketType type = ticketTypes.findLockedById(entry.getKey())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticket type not found"));
            Event event = type.getEvent();
            if (event.getStatus() != Event.Status.PUBLISHED || !event.getStartAt().isAfter(Instant.now())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Event is not on sale");
            }
            if (currency == null) {
                currency = event.getCurrency();
            } else if (!currency.equals(event.getCurrency())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "All tickets of an order must use the same currency");
            }
            if (type.getQuantitySold() + qty > type.getQuantityTotal()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Sold out: " + type.getName());
            }
            type.setQuantitySold(type.getQuantitySold() + qty); // saved at commit (dirty checking)
            total = total.add(type.getPrice().multiply(BigDecimal.valueOf(qty)));
            for (int i = 0; i < qty; i++) {
                Ticket t = new Ticket();
                t.setOrder(order);
                t.setTicketType(type);
                t.setPrice(type.getPrice());
                t.setHolderName(holder);
                t.setCode(UUID.randomUUID().toString()); // random, unguessable; UNIQUE in the DB as a safety net
                order.getTickets().add(t);
            }
        }
        order.setTotal(total);
        order.setCurrency(currency);
        return OrderDto.from(orders.save(order)); // cascade ALL: the tickets are saved with the order
    }

    @Transactional(readOnly = true)
    public Page<OrderDto> listMine(String email, Pageable pageable) {
        return orders.findByUserEmail(email, pageable).map(OrderDto::from);
    }

    @Transactional(readOnly = true)
    public OrderDto get(Long id, Authentication auth) {
        Order o = orders.findById(id).orElseThrow(OrderService::notFound);
        requireBuyerOrAdmin(o, auth);
        return OrderDto.from(o);
    }

    /** Only a PAID order, and only if every event starts more than 24h from now. Gives the tickets back. */
    @Transactional
    public OrderDto cancel(Long id, Authentication auth) {
        Order o = orders.findLockedById(id).orElseThrow(OrderService::notFound);
        requireBuyerOrAdmin(o, auth);
        if (o.getStatus() != Order.Status.PAID) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a PAID order can be cancelled");
        }
        Instant deadline = Instant.now().plus(CANCEL_DEADLINE);
        Map<Long, Integer> toRelease = new TreeMap<>(); // sorted by id: same lock order as create()
        for (Ticket t : o.getTickets()) {
            if (!t.getTicketType().getEvent().getStartAt().isAfter(deadline)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Orders can be cancelled only until 24 hours before the event");
            }
            toRelease.merge(t.getTicketType().getId(), 1, Integer::sum);
        }
        toRelease.forEach((typeId, qty) -> {
            TicketType type = ticketTypes.findLockedById(typeId).orElseThrow();
            type.setQuantitySold(type.getQuantitySold() - qty);
        });
        o.setStatus(Order.Status.CANCELLED);
        return OrderDto.from(o);
    }

    @Transactional(readOnly = true)
    public Page<TicketDto> listMyTickets(String email, Pageable pageable) {
        return tickets.findByOrderUserEmail(email, pageable).map(TicketDto::from);
    }

    @Transactional(readOnly = true)
    public Page<OrderDto> listForEvent(Long eventId, Authentication auth, Pageable pageable) {
        requireEventOwnerOrAdmin(eventId, auth);
        return orders.findByEventId(eventId, pageable).map(OrderDto::from);
    }

    @Transactional(readOnly = true)
    public SalesDto sales(Long eventId, Authentication auth) {
        Event e = requireEventOwnerOrAdmin(eventId, auth);
        return SalesDto.from(tickets.salesOf(eventId, Order.Status.PAID), e.getCurrency());
    }

    // ---------- helpers ----------

    /** 404, not 403: other users must not even learn that the order exists. */
    private static void requireBuyerOrAdmin(Order o, Authentication auth) {
        if (!EventService.isAdmin(auth) && !o.getUser().getEmail().equals(auth.getName())) {
            throw notFound();
        }
    }

    /** Event 404 if missing, then the same owner-or-ADMIN rule (403) used everywhere for events. */
    private Event requireEventOwnerOrAdmin(Long eventId, Authentication auth) {
        Event e = events.findById(eventId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found"));
        eventService.requireOwnerOrAdmin(e, auth);
        return e;
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found");
    }
}
