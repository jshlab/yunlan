package com.jzo2o.orders.manager.listener;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.json.JSONUtil;
import com.jzo2o.common.constants.MqConstants;
import com.jzo2o.common.model.msg.TradeStatusMsg;
import com.jzo2o.common.utils.StringUtils;
import com.jzo2o.orders.base.enums.OrderPayStatusEnum;
import com.jzo2o.orders.manager.service.IOrdersManagerService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.ExchangeTypes;
import org.springframework.amqp.rabbit.annotation.Exchange;
import org.springframework.amqp.rabbit.annotation.Queue;
import org.springframework.amqp.rabbit.annotation.QueueBinding;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 消费者
 */
@Component
@Slf4j
public class TradeStatusListener {

    @Resource
    private IOrdersManagerService ordersManagerService;

    @RabbitListener(bindings = @QueueBinding(
            value = @Queue(MqConstants.Queues.ORDERS_TRADE_UPDATE_STATUS),
            exchange = @Exchange(value = MqConstants.Exchanges.TRADE, type = ExchangeTypes.TOPIC),
            key = {MqConstants.RoutingKeys.TRADE_UPDATE_STATUS}
    ))
    public void onMessage(String msg) {
        //1.判断消息是否为空 如果为空则不处理
        if (StringUtils.isNotEmpty(msg)) {
            //2.把msg对象转换为TradeStatusMsg 类型的list集合
            List<TradeStatusMsg> list = JSONUtil.toList(msg, TradeStatusMsg.class);
            if (CollUtil.isEmpty(list)) {
                return;
            }
            //3.从集合中找出订单的消息 则当前的订单是支付成功的订单
            List<TradeStatusMsg> subList = list.stream().filter(m -> m.getProductAppId().equals("jzo2o.orders") &&
                    OrderPayStatusEnum.PAY_SUCCESS.getStatus() == m.getStatusCode().intValue()).collect(Collectors.toList());
            if (CollUtil.isEmpty(subList)) {
                return;
            }
            //4.调用service完成订单状态的修改
            for (TradeStatusMsg tradeStatusMsg : subList) {
                ordersManagerService.paySuccess(tradeStatusMsg);
            }
        }
    }
}
