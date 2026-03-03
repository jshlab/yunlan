package com.jzo2o.market.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.jzo2o.common.model.PageResult;
import com.jzo2o.market.model.domain.Activity;
import com.jzo2o.market.model.dto.request.ActivityQueryForPageReqDTO;
import com.jzo2o.market.model.dto.request.ActivitySaveReqDTO;
import com.jzo2o.market.model.dto.response.ActivityInfoResDTO;
import com.jzo2o.market.model.dto.response.SeizeCouponInfoResDTO;

import java.util.List;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author itcast
 * @since 2023-09-16
 */
public interface IActivityService extends IService<Activity> {


    void add(ActivitySaveReqDTO activitySaveReqDTO);

    PageResult<ActivityInfoResDTO> pageQuery(ActivityQueryForPageReqDTO activityQueryForPageReqDTO);

    ActivityInfoResDTO findById(Long id);

    void revoke(Long id);

    void updateStatus();

    /**
     * 活动预热
     */
    void preHeat();

    /**
     * 从缓存中获取活动的时间然后判断最新状态并返回
     * @param tabType
     * @return
     */
    List<SeizeCouponInfoResDTO> queryForListFromCache(Integer tabType);

    /**
     *通过活动的idd从redis中查询活动信息
     * @param id
     * @return
     */
    SeizeCouponInfoResDTO getActivityFromCache(Long id);

    /**
     * 根据活动的id扣减库存
     * @param activityId
     */
    void deductStock(Long activityId);

    /**
     * 同步数据 事务问题
     * @param userId
     * @param activityId
     */
    void syncData(Long userId, Long activityId);
}
