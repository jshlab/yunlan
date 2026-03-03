package com.jzo2o.market.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.jzo2o.api.market.dto.request.CouponUseBackReqDTO;
import com.jzo2o.api.market.dto.request.CouponUseReqDTO;
import com.jzo2o.api.market.dto.response.AvailableCouponsResDTO;
import com.jzo2o.api.market.dto.response.CouponUseResDTO;
import com.jzo2o.common.model.PageResult;
import com.jzo2o.market.model.domain.Coupon;
import com.jzo2o.market.model.dto.request.CouponOperationPageQueryReqDTO;
import com.jzo2o.market.model.dto.request.SeizeCouponReqDTO;
import com.jzo2o.market.model.dto.response.CouponInfoResDTO;

import java.math.BigDecimal;
import java.util.List;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author itcast
 * @since 2023-09-16
 */
public interface ICouponService extends IService<Coupon> {

    PageResult<CouponInfoResDTO> pageQuery(CouponOperationPageQueryReqDTO couponOperationPageQueryReqDTO);


    List<CouponInfoResDTO> myCoupon(Long lastId, Long userId, Integer status);

    /**
     * 过期优惠券处理
     */
    void processExpireCoupon();


    void revokeUser(Long activityId);

    /**
     * 抢购优惠券
     * @param seizeCouponReqDTO
     */
    void seizeCoupon(SeizeCouponReqDTO seizeCouponReqDTO);

    void saveCoupon(Long userId, Long activityId);

    /**
     * 获取可用优惠券列表
     * @param totalAmount
     * @return
     */
    List<AvailableCouponsResDTO> getAvailable(BigDecimal totalAmount);

    /**
     * 使用优惠券，并返回优惠金额  核销优惠券
     * @param couponUseReqDTO
     * @return
     */
    CouponUseResDTO use(CouponUseReqDTO couponUseReqDTO);

    /**
     * 取消订单 退回优惠券
     * @param couponUseBackReqDTO
     */
    void useBack(CouponUseBackReqDTO couponUseBackReqDTO);
}