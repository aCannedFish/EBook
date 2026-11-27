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

    /** 注入订单 RPC 客户端和书城用户仓库，沿用原 OrderService 接口。 */
    public DistributedOrderService(OrderCenterClient center, UserRepository users) {
        this.center = center;
        this.users = users;
    }

    /** 从订单中心读取指定用户的订单，再应用日期和书名筛选。 */
    @Override
    public List<OrderResponse> getOrders(
            Long userId, LocalDateTime from, LocalDateTime to, String title) {
        return filter(center.list(userId), from, to, title);
    }

    /** 核验管理员后读取订单中心的全部订单，再按界面条件过滤。 */
    @Override
    public List<OrderResponse> getAllOrdersForAdmin(
            Long operatorId, LocalDateTime from, LocalDateTime to, String title) {
        AdminGuard.ensureAdmin(users, operatorId);
        return filter(center.list(null), from, to, title);
    }

    /** 将订单所有者、订单号与目标状态交给订单中心更新。 */
    @Override
    public OrderResponse updateStatus(Long userId, String orderNo, String status) {
        return center.update(userId, orderNo, status);
    }

    /** 将旧结算接口的购物车行转换为订单命令，生成新请求编号并同步调用订单中心。 */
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

    /** 按订单创建时间和成交书名快照筛选，保留订单中心的时间倒序。 */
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
