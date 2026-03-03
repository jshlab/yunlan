package com.jzo2o.health.service.impl;

import com.jzo2o.health.model.domain.OrdersCancelled;
import com.jzo2o.health.mapper.OrdersCancelledMapper;
import com.jzo2o.health.service.IOrdersCancelledService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

/**
 * <p>
 * 订单取消表 服务实现类
 * </p>
 *
 * @author itcast
 * @since 2023-11-07
 */
@Service
public class OrdersCancelledServiceImpl extends ServiceImpl<OrdersCancelledMapper, OrdersCancelled> implements IOrdersCancelledService {

}
