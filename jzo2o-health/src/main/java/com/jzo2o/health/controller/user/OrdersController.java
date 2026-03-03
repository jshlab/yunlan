package com.jzo2o.health.controller.user;

import com.jzo2o.api.trade.enums.PayChannelEnum;
import com.jzo2o.health.model.dto.request.OrdersCancelReqDTO;
import com.jzo2o.health.model.dto.request.PlaceOrderReqDTO;
import com.jzo2o.health.model.dto.response.OrdersDetailResDTO;
import com.jzo2o.health.model.dto.response.OrdersPayResDTO;
import com.jzo2o.health.model.dto.response.OrdersResDTO;
import com.jzo2o.health.model.dto.response.PlaceOrderResDTO;
import com.jzo2o.health.service.IOrdersService;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiImplicitParam;
import io.swagger.annotations.ApiImplicitParams;
import io.swagger.annotations.ApiOperation;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;
import java.util.List;

/**
 * @author itcast
 */
@RestController("userOrdersController")
@RequestMapping("/user/orders")
@Api(tags = "用户端 - 订单相关接口")
public class OrdersController {
    @Resource
    private IOrdersService ordersService;

    @ApiOperation("下单接口")
    @PostMapping("/place")
    public PlaceOrderResDTO place(@RequestBody PlaceOrderReqDTO placeOrderReqDTO) {
        return ordersService.placeOrder(placeOrderReqDTO);
    }

    @ApiOperation("滚动分页查询")
    @GetMapping("/page")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "ordersStatus", value = "订单状态，0：未支付，100：待体检，200：已体检，300：已关闭，400：已取消", required = false, dataTypeClass = Integer.class),
            @ApiImplicitParam(name = "sortBy", value = "排序字段", required = false, dataTypeClass = Long.class)
    })
    public List<OrdersResDTO> pageQuery(@RequestParam(value = "ordersStatus", required = false) Integer ordersStatus,
                                        @RequestParam(value = "sortBy", required = false) Long sortBy) {
        return ordersService.memberPageQuery(ordersStatus, sortBy);
    }

    @GetMapping("/{id}")
    @ApiOperation("根据订单id查询")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "id", value = "订单id", required = true, dataTypeClass = Long.class)
    })
    public OrdersDetailResDTO detail(@PathVariable("id") Long id) {
        return ordersService.getDetail(id);
    }

    @PutMapping("/pay/{id}")
    @ApiOperation("订单支付")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "id", value = "订单id", required = true, dataTypeClass = Long.class),
            @ApiImplicitParam(name = "tradingChannel", value = "支付渠道：ALI_PAY、WECHAT_PAY", required = true, dataTypeClass = PayChannelEnum.class),
    })
    public OrdersPayResDTO pay(@PathVariable("id") Long id, @RequestParam("tradingChannel") PayChannelEnum tradingChannel) {
        return ordersService.pay(id, tradingChannel);
    }

    @GetMapping("/pay/{id}/result")
    @ApiOperation("查询订单支付结果")
    @ApiImplicitParams({
            @ApiImplicitParam(name = "id", value = "订单id", required = true, dataTypeClass = Long.class)
    })
    public OrdersPayResDTO payResult(@PathVariable("id") Long id) {
        //支付结果
        int payStatus = ordersService.getPayResultFromTradServer(id);
        return OrdersPayResDTO.builder().payStatus(payStatus).build();
    }

    @PutMapping("/cancel")
    @ApiOperation("订单取消")
    public void cancel(@RequestBody OrdersCancelReqDTO ordersCancelReqDTO) {
        ordersService.cancel(ordersCancelReqDTO);
    }

    @PutMapping("/refund")
    @ApiOperation("订单退款")
    public void refund(@RequestBody OrdersCancelReqDTO ordersCancelReqDTO) {
        ordersService.refund(ordersCancelReqDTO);
    }
}
