package com.jzo2o.market.controller.operation;

import com.jzo2o.common.model.PageResult;
import com.jzo2o.market.model.dto.request.CouponOperationPageQueryReqDTO;
import com.jzo2o.market.model.dto.response.CouponInfoResDTO;
import com.jzo2o.market.service.ICouponService;
import io.swagger.annotations.ApiOperation;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;

@RestController("operation_couponController")
@RequestMapping("/operation/coupon")
public class CouponController {
    @Resource
    private ICouponService couponService;

    /**
     * 查询优惠券领取记录
     * @param couponOperationPageQueryReqDTO
     * @return
     */
    @GetMapping("/page")
    @ApiOperation("查询优惠券领取记录")
    public PageResult<CouponInfoResDTO> page(CouponOperationPageQueryReqDTO couponOperationPageQueryReqDTO){
        return couponService.pageQuery(couponOperationPageQueryReqDTO);
    }



}
