package com.example.shop.web;

import com.example.shop.domain.OrderService;
import java.security.Principal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/** Pages for browsers. Errors need no code here: web-kit.html-errors shows them with templates/error.html. */
@Controller
class OrderPageController {

    private final OrderService orders;

    OrderPageController(OrderService orders) {
        this.orders = orders;
    }

    @GetMapping("/")
    String list(Model model, Principal user) {
        model.addAttribute("orders", orders.of(user.getName()));
        return "orders";
    }

    @GetMapping("/pages/orders/{id}")
    String detail(@PathVariable long id, Model model, Principal user) {
        model.addAttribute("order", orders.find(id, user.getName()));
        return "order";
    }
}
