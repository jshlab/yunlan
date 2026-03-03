package com.jzo2o.health.service;

import com.jzo2o.health.model.domain.OrdersRefund;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

/**
 * <p>
 * 订单退款表 服务类
 * </p>
 *
 * @author itcast
 * @since 2023-11-07
 */
public interface IOrdersRefundService extends IService<OrdersRefund> {

    /**
     * 查询指定数量的退款订单
     *
     * @param count 数量
     */
    List<OrdersRefund> queryRefundOrderListByCount(Integer count);
}
