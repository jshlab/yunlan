package com.jzo2o.orders.manager.handler;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.jzo2o.api.trade.RefundRecordApi;
import com.jzo2o.api.trade.dto.response.ExecutionResultResDTO;
import com.jzo2o.api.trade.enums.RefundStatusEnum;
import com.jzo2o.common.expcetions.CommonException;
import com.jzo2o.orders.base.enums.OrderPayStatusEnum;
import com.jzo2o.orders.base.enums.OrderRefundStatusEnum;
import com.jzo2o.orders.base.mapper.OrdersMapper;
import com.jzo2o.orders.base.model.domain.Orders;
import com.jzo2o.orders.base.model.domain.OrdersRefund;
import com.jzo2o.orders.manager.model.dto.OrderCancelDTO;
import com.jzo2o.orders.manager.service.IOrdersRefundService;
import com.jzo2o.orders.manager.service.impl.OrdersManagerServiceImpl;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.List;

@Component
@Slf4j
public class OrdersHandler{

    @Resource
    private OrdersManagerServiceImpl ordersManagerService;

    @Resource
    private IOrdersRefundService ordersRefundService;

    @Resource
    private RefundRecordApi refundRecordApi;

    @Resource
    private OrdersHandler ower;

    @Resource
    private OrdersMapper ordersMapper;


    /**
     * 取消超时的订单
     */
    @XxlJob("cancelOverTimePayOrder")
    public void cancelOverTimePayOrder(){
        //1.查询已过期未支付的订单
        List<Orders> ordersList = ordersManagerService.queryOverTimePayOrdersListByCount(100);
        //2.判断集合是否为空 如果为空不处理
        if(CollUtil.isEmpty(ordersList)){
            return;
        }
        //3.遍历每一个订单  然后调用关闭方法进行关闭
        for (Orders order : ordersList) {
            OrderCancelDTO orderCancelDTO = new OrderCancelDTO();
            BeanUtil.copyProperties(order,orderCancelDTO);
            orderCancelDTO.setCancelReason("订单超时未支付 系统自动取消");
            ordersManagerService.cancelByNoPay(orderCancelDTO);
        }
    }



    /**
     * 根据退款记录自动退款
     */
    @XxlJob("handleRefundOrders")
    public void handleRefundOrders(){
        //1.查询退款记录 如果很多 一次查询100行
        List<OrdersRefund> ordersRefundList = ordersRefundService.queryRefundOrderListByCount(100);
        //2.判断查询的记录是否为空为空则返回
        if(CollUtil.isEmpty(ordersRefundList)){
            return;
        }
        //3.遍历每一行记录然后进行退款
        for (OrdersRefund ordersRefund : ordersRefundList) {
            requestRefundOrder(ordersRefund);
        }
    }

    /**
     * 根据退款记录完成实际的退款操作
     * @param ordersRefund
     */
    private void requestRefundOrder(OrdersRefund ordersRefund) {
        ExecutionResultResDTO executionResultResDTO = null;
        try {
             executionResultResDTO =
                    refundRecordApi.refundTrading(ordersRefund.getTradingOrderNo(), ordersRefund.getRealPayAmount());
            ower.refundOrder(ordersRefund,executionResultResDTO);
        }catch (Exception e){
            log.error("退款异常 退款单号是:{}"+ordersRefund.getTradingOrderNo());
        }
    }

    /**
     * 更新退款状态
     * @param ordersRefund
     * @param executionResultResDTO
     */
    @Transactional(rollbackFor = Exception.class)
    public void refundOrder(OrdersRefund ordersRefund, ExecutionResultResDTO executionResultResDTO) {
        int refundStatus = OrderRefundStatusEnum.REFUNDING.getStatus();
        if(executionResultResDTO.getRefundStatus()== RefundStatusEnum.SUCCESS.getCode()){
            refundStatus=OrderRefundStatusEnum.REFUND_SUCCESS.getStatus();
        }
        LambdaUpdateWrapper<Orders> updateWrapper = Wrappers.<Orders>lambdaUpdate()
                .eq(Orders::getId, ordersRefund.getId())
                .eq(Orders::getPayStatus, OrderPayStatusEnum.PAY_SUCCESS.getStatus())
                .set(Orders::getRefundStatus, refundStatus)
                .set(ObjectUtil.isNotEmpty(executionResultResDTO.getRefundId()), Orders::getRefundId, executionResultResDTO.getRefundId())
                .set(ObjectUtil.isNotEmpty(executionResultResDTO.getRefundNo()), Orders::getRefundNo, executionResultResDTO.getRefundNo());
        int flag = ordersMapper.update(null, updateWrapper);
        if(flag<0){
            throw new CommonException("退款更新订单状态异常");
        }
        if(executionResultResDTO.getRefundStatus()==RefundStatusEnum.SUCCESS.getCode()){
            ordersRefundService.removeById(ordersRefund.getId());
        }
    }

    /**
     * 新启动一个线程请求退款
     * @param ordersRefundId
     */
    public void requestRefundNewThread(Long ordersRefundId){
        //启动一个线程请求第三方退款接口
        new Thread(()->{
            //查询退款记录
            OrdersRefund ordersRefund = ordersRefundService.getById(ordersRefundId);
            if(ObjectUtil.isNotNull(ordersRefund)){
                //请求退款
                requestRefundOrder(ordersRefund);
            }
        }).start();
    }

}
