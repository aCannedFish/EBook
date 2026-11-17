package com.ebook.backend.architecture;

import com.ebook.backend.dto.OrderResponse;
import com.ebook.backend.entity.CartItem;
import com.ebook.backend.repository.UserRepository;
import com.ebook.backend.service.OrderService;
import com.ebook.backend.service.support.AdminGuard;

import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** 保留书城原有订单接口，读写改由订单中心完成，购物车、订单列表和统计继续共用数据。 */
@Service
@Primary
@Profile("!test")
public class DistributedOrderService implements OrderService {
    private final OrderCenterClient center;
    private final UserRepository users;

    public DistributedOrderService(OrderCenterClient center, UserRepository users) {
        this.center = center;
        this.users = users;
    }

    @Override
    public List<OrderResponse> getOrders(
            Long userId, LocalDateTime from, LocalDateTime to, String title) {
        return filter(center.list(userId), from, to, title);
    }

    @Override
    public List<OrderResponse> getAllOrdersForAdmin(
            Long operatorId, LocalDateTime from, LocalDateTime to, String title) {
        AdminGuard.ensureAdmin(users, operatorId);
        return filter(center.list(null), from, to, title);
    }

    @Override
    public OrderResponse updateStatus(Long userId, String orderNo, String status) {
        return center.update(userId, orderNo, status);
    }

    @Override
    public List<OrderResponse> createOrders(Long userId, List<CartItem> items) {
        String username = users.findById(userId).orElseThrow().getUsername();
        List<OrderCommand.Line> lines =
                items.stream()
                        .map(item -> new OrderCommand.Line(item.getBookId(), item.getQty()))
                        .toList();
        return List.of(
                center.place(
                        new OrderCommand(
                                UUID.randomUUID().toString(),
                                userId,
                                username,
                                lines,
                                false,
                                false)));
    }

    private List<OrderResponse> filter(
            List<OrderResponse> orders, LocalDateTime from, LocalDateTime to, String title) {
        String keyword = title == null ? "" : title.toLowerCase();
        return orders.stream()
                .filter(
                        order -> {
                            LocalDateTime date = LocalDateTime.parse(order.getCreatedAt());
                            return (from == null || !date.isBefore(from))
                                    && (to == null || !date.isAfter(to));
                        })
                .filter(
                        order ->
                                keyword.isBlank()
                                        || order.getItems().stream()
                                                .anyMatch(
                                                        item ->
                                                                item.getTitle() != null
                                                                        && item.getTitle()
                                                                                .toLowerCase()
                                                                                .contains(keyword)))
                .toList();
    }
}
