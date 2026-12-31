package com.helpflow.agent;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Component
@Order(20)
class DemoBusinessData implements ApplicationRunner {
    private final BusinessMapper data;
    private final boolean enabled;

    DemoBusinessData(BusinessMapper data, @Value("${helpflow.auth.demo-password}") String password) {
        this.data = data;
        this.enabled = !password.isBlank();
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!enabled) return;
        Instant now = Instant.now();
        Instant ordered = now.minus(3, ChronoUnit.DAYS);
        data.seedOrder("alpha", "10086", "便携蓝牙音箱", 23900, "PAID", ordered, now);
        data.seedLogistics("alpha", "10086", null, null, "PENDING", "仓库调拨中，尚未生成运单。", now);
        data.seedPolicy("alpha", "星澜零售退货规则", 7, "签收后 7 天内可申请。涉及退款须由客服审批。");
        data.seedOrder("beta", "10086", "桌面扩展坞", 18900, "SHIPPED", ordered, now);
        data.seedLogistics("beta", "10086", "演示快递", "HF-DEMO-318", "IN_TRANSIT", "包裹已交承运商。", now);
        data.seedPolicy("beta", "北辰硬件售后规则", 14, "签收后 14 天内提交售后申请，实际退款须审批。");
        data.seedOrder("alpha", "10087", "折叠台灯", 12900, "SHIPPED", ordered, now);
        data.seedLogistics("alpha", "10087", "演示快递", "HF-ALPHA-1087", "IN_TRANSIT", "包裹已离开转运中心。", now);
        data.seedOrder("alpha", "10088", "便携充电器", 9900, "DELIVERED", ordered, now);
        data.seedLogistics("alpha", "10088", "演示快递", "HF-ALPHA-1088", "DELIVERED", "包裹已签收。", now);
        data.seedOrder("beta", "20087", "无线键盘", 21900, "PAID", ordered, now);
        data.seedLogistics("beta", "20087", null, null, "PENDING", "仓库正在拣货。", now);
        data.seedOrder("beta", "20088", "屏幕支架", 13900, "DELIVERED", ordered, now);
        data.seedLogistics("beta", "20088", "演示快递", "HF-BETA-2088", "DELIVERED", "包裹已签收。", now);
    }
}
