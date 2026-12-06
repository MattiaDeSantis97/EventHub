package it.eventhub.order;

import it.eventhub.order.OrderDtos.OrderDto;
import it.eventhub.order.OrderDtos.OrderRequest;
import it.eventhub.order.OrderDtos.SalesDto;
import it.eventhub.order.OrderDtos.TicketDto;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * Orders and tickets. Any logged-in user can buy (SecurityConfig: anyRequest().authenticated()).
 * The event endpoints (orders of an event, sales) are for the organizer of that event or an ADMIN.
 */
@RestController
@RequiredArgsConstructor
public class OrderController {

    private static final String ORGANIZER_OR_ADMIN = "hasAnyRole('ORGANIZER', 'ADMIN')";

    private final OrderService orderService;

    @PostMapping("/api/orders")
    @ResponseStatus(HttpStatus.CREATED)
    public OrderDto create(@Valid @RequestBody OrderRequest req, Authentication auth) {
        return orderService.create(req, auth.getName());
    }

    @GetMapping("/api/orders/mine")
    public Page<OrderDto> mine(Authentication auth,
                               @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return orderService.listMine(auth.getName(), pageable);
    }

    // Buyer or ADMIN, otherwise 404.
    @GetMapping("/api/orders/{id}")
    public OrderDto get(@PathVariable Long id, Authentication auth) {
        return orderService.get(id, auth);
    }

    @PostMapping("/api/orders/{id}/cancel")
    public OrderDto cancel(@PathVariable Long id, Authentication auth) {
        return orderService.cancel(id, auth);
    }

    @GetMapping("/api/tickets/mine")
    public Page<TicketDto> myTickets(Authentication auth,
                                     @PageableDefault(size = 20, sort = "id", direction = Sort.Direction.DESC) Pageable pageable) {
        return orderService.listMyTickets(auth.getName(), pageable);
    }

    @GetMapping("/api/events/{eventId}/orders")
    @PreAuthorize(ORGANIZER_OR_ADMIN)
    public Page<OrderDto> eventOrders(@PathVariable Long eventId, Authentication auth,
                                      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return orderService.listForEvent(eventId, auth, pageable);
    }

    @GetMapping("/api/events/{eventId}/sales")
    @PreAuthorize(ORGANIZER_OR_ADMIN)
    public SalesDto sales(@PathVariable Long eventId, Authentication auth) {
        return orderService.sales(eventId, auth);
    }
}
