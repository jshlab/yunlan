package com.jzo2o.market.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.jzo2o.common.expcetions.CommonException;
import com.jzo2o.common.model.PageResult;
import com.jzo2o.common.utils.DateUtils;
import com.jzo2o.common.utils.NumberUtils;
import com.jzo2o.market.constants.TabTypeConstants;
import com.jzo2o.market.enums.ActivityStatusEnum;
import com.jzo2o.market.mapper.ActivityMapper;
import com.jzo2o.market.mapper.CouponMapper;
import com.jzo2o.market.model.domain.Activity;
import com.jzo2o.market.model.dto.request.ActivityQueryForPageReqDTO;
import com.jzo2o.market.model.dto.request.ActivitySaveReqDTO;
import com.jzo2o.market.model.dto.response.ActivityInfoResDTO;
import com.jzo2o.market.model.dto.response.SeizeCouponInfoResDTO;
import com.jzo2o.market.service.IActivityService;
import com.jzo2o.market.service.ICouponService;
import com.jzo2o.market.service.ICouponWriteOffService;
import com.jzo2o.mysql.utils.PageUtils;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static com.jzo2o.market.constants.RedisConstants.RedisKey.ACTIVITY_CACHE_LIST;
import static com.jzo2o.market.constants.RedisConstants.RedisKey.COUPON_RESOURCE_STOCK;
import static com.jzo2o.market.enums.ActivityStatusEnum.*;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 * @author itcast
 * @since 2023-09-16
 */
@Service
public class ActivityServiceImpl extends ServiceImpl<ActivityMapper, Activity> implements IActivityService {
    private static final int MILLION = 1000000;

    @Resource
    private RedisTemplate redisTemplate;

    @Resource
    private ICouponService couponService;

    @Resource
    private ICouponWriteOffService couponWriteOffService;

    @Resource
    private CouponMapper couponMapper;

    @Resource
    private ActivityServiceImpl ower;

    //优惠券新增接口
    @Override
    public void add(ActivitySaveReqDTO activitySaveReqDTO) {
        //逻辑校验
        activitySaveReqDTO.check();
        //数据类型组装
        Activity activity = BeanUtil.toBean(activitySaveReqDTO, Activity.class);
        if (activity.getId() == null) {
            activity.setStatus(NO_DISTRIBUTE.getStatus());
            activity.setStockNum(activitySaveReqDTO.getTotalNum());
            baseMapper.insert(activity);
        } else {
            baseMapper.updateById(activity);
        }

    }

    //分页查询优惠券
    @Override
    public PageResult<ActivityInfoResDTO> pageQuery(ActivityQueryForPageReqDTO activityQueryForPageReqDTO) {
        Page<Activity> page = PageUtils.parsePageQuery(activityQueryForPageReqDTO, Activity.class);
        LambdaQueryWrapper<Activity> queryWrapper = Wrappers.<Activity>lambdaQuery()
                .eq(ObjectUtil.isNotEmpty(activityQueryForPageReqDTO.getId()), Activity::getId, activityQueryForPageReqDTO.getId())
                .like(ObjectUtil.isNotEmpty(activityQueryForPageReqDTO.getName()), Activity::getName, activityQueryForPageReqDTO.getName())
                .eq(ObjectUtil.isNotEmpty(activityQueryForPageReqDTO.getType()), Activity::getType, activityQueryForPageReqDTO.getType())
                .eq(ObjectUtil.isNotEmpty(activityQueryForPageReqDTO.getStatus()), Activity::getStatus, activityQueryForPageReqDTO.getStatus())
                .orderByDesc(Activity::getId);
        Page<Activity> selectPage = baseMapper.selectPage(page, queryWrapper);
        return PageUtils.toPage(selectPage, ActivityInfoResDTO.class);
    }

    //查询优惠券活动详情接口
    @Override
    public ActivityInfoResDTO findById(Long id) {
        //1.获取活动
        Activity activity = baseMapper.selectById(id);
        //2.参数校验
        if (ObjectUtil.isEmpty(activity)) {
            return new ActivityInfoResDTO();
        }
        //4.类型转换
        ActivityInfoResDTO activityInfoResDTO = BeanUtil.toBean(activity, ActivityInfoResDTO.class);
        //5.领取数量
        Integer receiveNum = activity.getTotalNum() - activity.getStockNum();
        activityInfoResDTO.setReceiveNum(receiveNum);
        //6.核销量
        Integer writeOffNum = couponWriteOffService.countByActivityId(id);
        activityInfoResDTO.setWriteOffNum(NumberUtils.null2Zero(writeOffNum));
        return activityInfoResDTO;
    }

    // 撤销优惠券活动接口
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void revoke(Long id) {
        //对于待生效及进行中的活动如果要进行终止可以执行撤销操作，执行后活动状态改为作废
        Activity activity = getById(id);
        if (activity.getStatus() == ActivityStatusEnum.NO_DISTRIBUTE.getStatus() || activity.getStatus() == ActivityStatusEnum.DISTRIBUTING.getStatus()) {
            activity.setStatus(ActivityStatusEnum.VOIDED.getStatus());
            baseMapper.updateById(activity);
        }
        // 2.未使用优惠券作废
        couponService.revokeUser(id);

    }

    @Override
    public void updateStatus() {
        LocalDateTime now = DateUtils.now();
        // 1.更新已经进行中的状态
        lambdaUpdate()
                .eq(Activity::getStatus, NO_DISTRIBUTE.getStatus())//检索待生效的活动
                .set(Activity::getStatus, ActivityStatusEnum.DISTRIBUTING.getStatus())//更新活动状态为进行中
                .le(Activity::getDistributeStartTime, now)//活动开始时间小于等于当前时间
                .gt(Activity::getDistributeEndTime, now)//活动结束时间大于当前时间
                .update();
        // 2.更新已经结束的
        lambdaUpdate()
                .set(Activity::getStatus, LOSE_EFFICACY.getStatus())//更新活动状态为已失效
                .in(Activity::getStatus, Arrays.asList(DISTRIBUTING.getStatus(), NO_DISTRIBUTE.getStatus()))//检索待生效及进行中的活动
                .lt(Activity::getDistributeEndTime, now)//活动结束时间小于当前时间
                .update();
    }

    /**
     * 活动预热
     */
    @Override
    public void preHeat() {
        //1.根据条件查询符合要求的活动数据
        /*
        select * from activity
        where status in（1,2)
        and distribute_start_time <= date_add(now(),interval 30 day)
        */
        List<Activity> activityList = lambdaQuery()
                .in(Activity::getStatus, Arrays.asList(NO_DISTRIBUTE.getStatus(), DISTRIBUTING.getStatus()))
                .le(Activity::getDistributeStartTime, LocalDateTime.now().plus(30, ChronoUnit.DAYS))
                .list();
        //2.如果查询到的活动数据是空的那么我们需要给一个空的集合（为了解决用户查询不到数据的问题）
        if (CollUtil.isEmpty(activityList)) {
            activityList = new ArrayList<>();
        }
        //3.把活动对象转换为SeizeCouponInfoResDTO 对象
        List<SeizeCouponInfoResDTO> dtoList = BeanUtil.copyToList(activityList, SeizeCouponInfoResDTO.class);
        //4.把数据存到redis
        redisTemplate.opsForValue().set(ACTIVITY_CACHE_LIST, JSONUtil.toJsonStr(dtoList));

        //5.遍历每一个活动  过滤出待开始的活动  把当前活动的库存存储到redis
        activityList.stream().filter(item->getStatus(item.getDistributeStartTime(),item.getDistributeEndTime())==NO_DISTRIBUTE.getStatus())
                .peek(item->{
                    redisTemplate.opsForHash().put(String.format(COUPON_RESOURCE_STOCK,item.getId() % 10),item.getId(),item.getStockNum());
                }).collect(Collectors.toList());
        //6.遍历每一个活动 然后过滤出已经开始的活动 然后判断redis 是否又缓存库存  如果没有侧缓存 如果有 则不做任何处理
        activityList.stream().filter(item->getStatus(item.getDistributeStartTime(),item.getDistributeEndTime())==DISTRIBUTING.getStatus())
                .peek(item->{
                    //如果redis中没有数据则存储这个key-vaLuee如果已经有这个key-vaLue 就不存储
                    redisTemplate.opsForHash().putIfAbsent(String.format(COUPON_RESOURCE_STOCK,item.getId() % 10),item.getId(),item.getStockNum());
                }).collect(Collectors.toList());
    }

    /**
     * 从缓存中获取活动的时间然后判断最新状态并返回
     *
     * @param tabType
     * @return
     */
    @Override
    public List<SeizeCouponInfoResDTO> queryForListFromCache(Integer tabType) {
        //1.从redis中获取所有缓存的数据
        Object jsonList = redisTemplate.opsForValue().get(ACTIVITY_CACHE_LIST);
        //2.断数据是否为空为空就直接返回不为空把获取到的数据转换位dto
        if (ObjectUtil.isEmpty(jsonList)) {
            return new ArrayList<>();
        }
        List<SeizeCouponInfoResDTO> dtoList = JSONUtil.toList(jsonList.toString(), SeizeCouponInfoResDTO.class);
        //3.遍历每一个活动然后根据每一个活动的时间获取他的最新的状态
        tabType = tabType == TabTypeConstants.SEIZING ? DISTRIBUTING.getStatus() : NO_DISTRIBUTE.getStatus();
        Integer finalTabType = tabType;
        List<SeizeCouponInfoResDTO> subList = dtoList.stream()
                .filter(item -> getStatus(item.getDistributeStartTime(), item.getDistributeEndTime()) == finalTabType)
                .peek(item -> {
                    item.setRemainNum(item.getStockNum());
                    item.setStatus(finalTabType);
                }).collect(Collectors.toList());

        //4.返回数据
        return subList;
    }




    private int getStatus(LocalDateTime distributeStartTime, LocalDateTime distributeEndTime) {
        LocalDateTime now = LocalDateTime.now();
        if (now.isBefore(distributeStartTime)) {
            //待生效
            return NO_DISTRIBUTE.getStatus();
        }else if(now.isBefore(distributeEndTime)&& now.isAfter(distributeStartTime)){
            //进行中
            return DISTRIBUTING.getStatus();
        }else if(now.isAfter(distributeEndTime)){
            //已失效
            return LOSE_EFFICACY.getStatus();
        }
        return NO_DISTRIBUTE.getStatus();
    }

    /**
     * 通过活动的id 从redis查询活动的信息
     * @param id
     * @return
     */
    @Override
    public SeizeCouponInfoResDTO getActivityFromCache(Long id) {
        //1.redis中获取到所有的活动(json)
        Object jsonList = redisTemplate.opsForValue().get(ACTIVITY_CACHE_LIST);
        //2.判断json数据是否为空如果为空则返回nuLL
        if(ObjectUtil.isEmpty(jsonList)){
            return null;
        }
        //3.如果不为空则把json转化位List集合)SeizeCouponInfoResDTO)
        List<SeizeCouponInfoResDTO> list = JSONUtil.toList(jsonList.toString(), SeizeCouponInfoResDTO.class);
        if(ObjectUtil.isEmpty(list)){
            return null;
        }
        //4.遍历List集合然后通过对比每个对象的id查找到我们需要的活动并返回
        SeizeCouponInfoResDTO resDTO = list.stream().filter(item -> id.equals(item.getId())).findFirst().orElse(null);
        return resDTO;
    }

    /**
     * 根据活动的id扣减库存
     * @param activityId
     */
    @Override
    @Transactional
    public void deductStock(Long activityId) {
        boolean update = lambdaUpdate()
                .setSql("stock_num = stock_num-1")
                .eq(Activity::getId, activityId)
                .gt(Activity::getStockNum, 0)
                .update();
        if(!update){
            throw new CommonException("扣减优惠券库存失败，活动id:"+activityId);
        }
    }

    /**
     * 同步数据 事务问题
     * @param userId
     * @param activityId
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void syncData(Long userId, Long activityId) {
        //1.更新活动的库存
        ower.deductStock(activityId);
        //2.新增一个领券记录
        couponService.saveCoupon(userId,activityId);
    }


}
