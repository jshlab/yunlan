package com.jzo2o.market.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.ObjectUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.jzo2o.api.customer.CommonUserApi;
import com.jzo2o.api.customer.dto.response.CommonUserResDTO;
import com.jzo2o.api.market.dto.request.CouponUseBackReqDTO;
import com.jzo2o.api.market.dto.request.CouponUseReqDTO;
import com.jzo2o.api.market.dto.response.AvailableCouponsResDTO;
import com.jzo2o.api.market.dto.response.CouponUseResDTO;
import com.jzo2o.common.expcetions.BadRequestException;
import com.jzo2o.common.expcetions.CommonException;
import com.jzo2o.common.expcetions.DBException;
import com.jzo2o.common.model.PageResult;
import com.jzo2o.common.utils.BeanUtils;
import com.jzo2o.common.utils.DateUtils;
import com.jzo2o.common.utils.IdUtils;
import com.jzo2o.common.utils.NumberUtils;
import com.jzo2o.market.enums.CouponStatusEnum;
import com.jzo2o.market.mapper.CouponMapper;
import com.jzo2o.market.model.domain.Activity;
import com.jzo2o.market.model.domain.Coupon;
import com.jzo2o.market.model.domain.CouponUseBack;
import com.jzo2o.market.model.domain.CouponWriteOff;
import com.jzo2o.market.model.dto.request.CouponOperationPageQueryReqDTO;
import com.jzo2o.market.model.dto.request.SeizeCouponReqDTO;
import com.jzo2o.market.model.dto.response.CouponInfoResDTO;
import com.jzo2o.market.model.dto.response.SeizeCouponInfoResDTO;
import com.jzo2o.market.service.IActivityService;
import com.jzo2o.market.service.ICouponService;
import com.jzo2o.market.service.ICouponUseBackService;
import com.jzo2o.market.service.ICouponWriteOffService;
import com.jzo2o.market.utils.CouponUtils;
import com.jzo2o.mvc.utils.UserContext;
import com.jzo2o.mysql.utils.PageUtils;
import com.jzo2o.redis.utils.RedisSyncQueueUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

import static com.jzo2o.common.constants.ErrorInfo.Code.SEIZE_COUPON_FAILD;
import static com.jzo2o.market.constants.RedisConstants.RedisKey.*;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 * @author itcast
 * @since 2023-09-16
 */
@Service
@Slf4j
public class CouponServiceImpl extends ServiceImpl<CouponMapper, Coupon> implements ICouponService {

    @Resource(name = "seizeCouponScript")
    private DefaultRedisScript<String> seizeCouponScript;

    @Resource
    private RedisTemplate redisTemplate;

    @Resource
    private IActivityService activityService;

    @Resource
    private ICouponUseBackService couponUseBackService;

    @Resource
    private ICouponWriteOffService couponWriteOffService;

    @Resource
    private CommonUserApi commonUserApi;


    @Override
    public PageResult<CouponInfoResDTO> pageQuery(CouponOperationPageQueryReqDTO couponOperationPageQueryReqDTO) {
        Page<Coupon> page = PageUtils.parsePageQuery(couponOperationPageQueryReqDTO, Coupon.class);
        LambdaQueryWrapper<Coupon> queryWrapper = Wrappers.<Coupon>lambdaQuery().eq(Coupon::getActivityId, couponOperationPageQueryReqDTO.getActivityId());
        Page<Coupon> couponPage = baseMapper.selectPage(page, queryWrapper);
        return PageUtils.toPage(couponPage,CouponInfoResDTO.class);
    }

    //我的优惠券列表接口
    @Override
    public List<CouponInfoResDTO> myCoupon(Long lastId, Long userId, Integer status) {
        // 1.校验
        if (status > 3 || status < 1) {
            throw new BadRequestException("请求状态不存在");
        }
        //2.查询条件
        List<Coupon> list = lambdaQuery()
                .eq(Coupon::getUserId, userId)
                .eq(Coupon::getStatus, status)
                .orderByDesc(Coupon::getCreateTime)
                .lt(ObjectUtil.isNotEmpty(lastId),Coupon::getId,lastId)
                .last(" limit 10 ")
                .list();
        //3.判空
        if(ObjectUtil.isEmpty(list)){
            return new ArrayList<>();
        }
        List<CouponInfoResDTO> dtoList = BeanUtil.copyToList(list, CouponInfoResDTO.class);
        return dtoList;
    }

    /**
     * 优惠券过期处理
     */
    @Override
    public void processExpireCoupon() {
        lambdaUpdate()
                .eq(Coupon::getStatus, CouponStatusEnum.NO_USE.getStatus())
                .set(Coupon::getStatus, CouponStatusEnum.INVALID.getStatus())
                .le(Coupon::getValidityTime, DateUtils.now())
                .update();
    }

    /**
     * 作废指定活动未使用的优惠券
     * @param activityId
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void revokeUser(Long activityId) {
        lambdaUpdate()
                .set(Coupon::getStatus, CouponStatusEnum.VOIDED.getStatus())
                .eq(Coupon::getActivityId, activityId)
                .eq(Coupon::getStatus, CouponStatusEnum.NO_USE.getStatus())
                .update();
    }

    /**
     * 抢购优惠券
     * @param seizeCouponReqDTO
     */
    @Override
    public void seizeCoupon(SeizeCouponReqDTO seizeCouponReqDTO) {
        //1.参数校验 不合法抛异常
        if(ObjectUtil.isEmpty(seizeCouponReqDTO) || ObjectUtil.isEmpty(seizeCouponReqDTO.getId())){
            throw new CommonException("参数异常");
        }
        //2.通过优惠券的id 查询优惠券的信息 (起始时间,结束时间)
        SeizeCouponInfoResDTO activity =  activityService.getActivityFromCache(seizeCouponReqDTO.getId());
        //3.判断优惠券的信息是否为空  为空抛出异常
        if(ObjectUtil.isEmpty(activity)){
            throw new CommonException("活动异常 请稍后重试");
        }
        //4.判断优惠券是否开始  如果没有开始 则抛出异常
        LocalDateTime now = LocalDateTime.now();
        if (activity.getDistributeStartTime().isAfter(now)) {
            throw new CommonException("活动尚未开始 请稍后抢购");
        }
        //5.判断优惠券是否结束  如果结束 则抛出异常
        if(activity.getDistributeEndTime().isBefore(now)){
            throw new CommonException("活动已结束 请下次领取");
        }
        //6.构建lua的参数 并调用lua脚本抢购优惠券
        //argv：抢券活动id
        Long activityId = seizeCouponReqDTO.getId();
        // argv: 用户id
        Long userId = UserContext.currentUserId();
        Integer index = (int)(activityId % 10);
        // 同步队列redisKey
        String couponSeizeSyncRedisKey = RedisSyncQueueUtils.getQueueRedisKey(COUPON_SEIZE_SYNC_QUEUE_NAME, index);
        // 资源库存redisKey
        String resourceStockRedisKey = String.format(COUPON_RESOURCE_STOCK, index);
        // 抢券成功列表
        String couponSeizeListRedisKey = String.format(COUPON_SEIZE_LIST,activityId, index);

        List<String> list = Arrays.asList(couponSeizeSyncRedisKey, resourceStockRedisKey, couponSeizeListRedisKey);
        Object execute = redisTemplate.execute(seizeCouponScript, list, activityId, userId);
        log.info("执行结果:{}", execute);
        //7.根据抢购的信息返回不同的结果
        if (execute == null) {
            throw new CommonException(SEIZE_COUPON_FAILD, "抢券失败");
        }
        long result = NumberUtils.parseLong(execute.toString());
        if (result > 0) {
            return;
        }
        if (result == -1) {
            throw new CommonException(SEIZE_COUPON_FAILD, "限领一张");
        }
        if (result == -2 || result == -4) {
            throw new CommonException(SEIZE_COUPON_FAILD, "已抢光!");
        }
        throw new CommonException(SEIZE_COUPON_FAILD, "抢券失败");
    }

    /**
     * 增加领取记录
     * @param userId
     * @param activityId
     */
    @Override
    @Transactional
    public void saveCoupon(Long userId, Long activityId) {
        //1.通过commonUserApi获取用户信息
        CommonUserResDTO commonUserResDTO = commonUserApi.findById(userId);

        //2.通过活动id 获取活动信息
        Activity activity = activityService.getById(activityId);
        // 2.新增优惠券
        Coupon coupon = new Coupon();
        coupon.setId(IdUtils.getSnowflakeNextId());
        coupon.setActivityId(activityId);
        coupon.setUserId(userId);
        coupon.setUserName(commonUserResDTO.getNickname());
        coupon.setUserPhone(commonUserResDTO.getPhone());
        coupon.setName(activity.getName());
        coupon.setType(activity.getType());
        coupon.setDiscountAmount(activity.getDiscountAmount());
        coupon.setDiscountRate(activity.getDiscountRate());
        coupon.setAmountCondition(activity.getAmountCondition());
        coupon.setValidityTime(DateUtils.now().plusDays(activity.getValidityDays()));
        coupon.setStatus(CouponStatusEnum.NO_USE.getStatus());

        save(coupon);
    }

    /**
     * 获取可用优惠券列表
     * @param totalAmount
     * @return
     */
    @Override
    public List<AvailableCouponsResDTO> getAvailable(BigDecimal totalAmount) {
        List<Coupon> couponList = lambdaQuery()
                .eq(Coupon::getUserId, UserContext.currentUserId())  //设置用户id
                .le(Coupon::getAmountCondition, totalAmount)  //满减金额<=订单金额
                //.le(Coupon::getDiscountAmount, totalAmount)  //优惠金额<=订单金额
                .gt(Coupon::getValidityTime, LocalDateTime.now()) //过期时间大于当前时间
                .eq(Coupon::getStatus, CouponStatusEnum.NO_USE.getStatus())
                .list();
        if(ObjectUtil.isEmpty(couponList)){
            return new ArrayList<>();
        }
        // 2.组装数据计算优惠金额
        List<AvailableCouponsResDTO> list = couponList.stream()
                .peek(coupon -> coupon.setDiscountAmount(CouponUtils.calDiscountAmount(coupon, totalAmount)))
                //过滤优惠金额大于0且小于订单金额的优惠券
                .filter(coupon -> coupon.getDiscountAmount().compareTo(new BigDecimal(0)) > 0 && coupon.getDiscountAmount().compareTo(totalAmount) < 0)
                // 类型转换
                .map(coupon -> BeanUtils.copyBean(coupon, AvailableCouponsResDTO.class))
                //按优惠金额降序排
                .sorted(Comparator.comparing(AvailableCouponsResDTO::getDiscountAmount).reversed())
                .collect(Collectors.toList());
        return list;
    }

    /**
     * 使用优惠券，并返回优惠金额 核销优惠券
     * @param couponUseReqDTO
     * @return
     */
    @Override
    public CouponUseResDTO use(CouponUseReqDTO couponUseReqDTO) {
        //1.校验参数不合法抛出异常
        if(ObjectUtil.isEmpty(couponUseReqDTO) || ObjectUtil.isEmpty(couponUseReqDTO.getOrdersId())
        || ObjectUtil.isEmpty(couponUseReqDTO.getId()))
        {
            throw new CommonException("参数异常 请检查后重试");
        }
        //2.根据优惠卷的id查询优惠卷信息
        Coupon coupon = getById(couponUseReqDTO.getId());
        //3.判断优惠卷是否为空如果为空则抛出异常  优惠券的状态!=待使用
        if(ObjectUtil.isEmpty(coupon) || coupon.getStatus()!=CouponStatusEnum.NO_USE.getStatus()){
            throw new CommonException("优惠卷异常请重新选择后提交");
        }
        //4.判断当前查询到的优惠卷是否是自己的如果不是则抛出异常
        if(!coupon.getUserId().equals(UserContext.currentUserId())){
           throw new CommonException("请勿核销他人的优惠卷");
        }
        //5.更新优惠卷记录表
        boolean update = lambdaUpdate()
                .eq(Coupon::getId, couponUseReqDTO.getId())
                .eq(Coupon::getStatus, CouponStatusEnum.NO_USE.getStatus())
                .gt(Coupon::getValidityTime, DateUtils.now())
                .le(Coupon::getAmountCondition, couponUseReqDTO.getTotalAmount())
                .set(Coupon::getOrdersId, couponUseReqDTO.getOrdersId())
                .set(Coupon::getStatus, CouponStatusEnum.USED.getStatus())
                .set(Coupon::getUseTime, DateUtils.now())
                .update();
        if (!update) {
            throw new DBException("优惠券核销失败");
        }
        //6.新增一行核销记录表
        CouponWriteOff couponWriteOff = CouponWriteOff.builder()
                .id(IdUtils.getSnowflakeNextId())
                .couponId(couponUseReqDTO.getId())
                .userId(UserContext.currentUserId())
                .ordersId(couponUseReqDTO.getOrdersId())
                .activityId(coupon.getActivityId())
                .writeOffTime(DateUtils.now())
                .writeOffManName(coupon.getUserName())
                .writeOffManPhone(coupon.getUserPhone())
                .build();
        if(!couponWriteOffService.save(couponWriteOff)){
            throw new DBException("优惠券核销失败");
        }
        //7.计算当前优惠卷的优惠金额并返回
        BigDecimal discountAmount = CouponUtils.calDiscountAmount(coupon, couponUseReqDTO.getTotalAmount());
        CouponUseResDTO couponUseResDTO = new CouponUseResDTO();
        couponUseResDTO.setDiscountAmount(discountAmount);
        return couponUseResDTO;
    }

    /**
     * 取消订单 退回优惠券
     * @param couponUseBackReqDTO
     */
    @Override
    public void useBack(CouponUseBackReqDTO couponUseBackReqDTO) {
        //1.校验参数不合法抛出异常
        if(ObjectUtil.isEmpty(couponUseBackReqDTO) || ObjectUtil.isEmpty(couponUseBackReqDTO.getId())
         ||ObjectUtil.isEmpty(couponUseBackReqDTO.getOrdersId()) || ObjectUtil.isEmpty(couponUseBackReqDTO.getUserId())){
           return;
        }
        //2.根据优惠卷的id查询优惠卷信息
        Coupon coupon = getById(couponUseBackReqDTO.getId());
        //3.判断优惠卷是否为空如果为空则抛出异常  优惠券的状态!=待使用
        if(ObjectUtil.isEmpty(coupon) || coupon.getStatus()!=CouponStatusEnum.USED.getStatus()){
            throw new CommonException("惠卷异常请重新选择后提交");
        }
        //4.判断当前查询到的优惠卷是否是自己的如果不是则抛出异常
        if(!coupon.getUserId().equals(UserContext.currentUserId())){
            throw new CommonException("请勿核销他人的优惠卷");
        }
        //5.更新优惠卷记录表
        boolean update = lambdaUpdate()
                .eq(Coupon::getId, couponUseBackReqDTO.getId())
                .eq(Coupon::getStatus, CouponStatusEnum.USED.getStatus())
                .gt(Coupon::getValidityTime, DateUtils.now())
                .set(Coupon::getOrdersId, couponUseBackReqDTO.getOrdersId())
                .set(Coupon::getStatus, CouponStatusEnum.NO_USE.getStatus())
                .set(Coupon::getUseTime, DateUtils.now())
                .update();
        if (!update) {
            throw new DBException("优惠券核销失败");
        }
        //6.新增一行优惠券回退记录
        CouponUseBack couponUseBack = new CouponUseBack();
        couponUseBack.setId(generateCouponId());
        couponUseBack.setCouponId(couponUseBackReqDTO.getId());
        couponUseBack.setUserId(UserContext.currentUserId());
        couponUseBack.setUseBackTime(LocalDateTime.now());
        couponUseBack.setWriteOffTime(coupon.getUseTime());
        couponUseBackService.save(couponUseBack);
        //7.删除核销表的记录
        couponWriteOffService.deleteById(couponUseBackReqDTO.getId(),couponUseBackReqDTO.getUserId());

    }


    /**
     * 生成唯一的优惠券id 要求19为(yyMMdd+自增长的id)
     *
     * @return
     */
    private Long generateCouponId() {
        Long couponId = redisTemplate.opsForValue().increment("couponId", 1);
        couponId = DateUtils.getFormatDate(LocalDateTime.now(), "yyMMdd") * 10000000000000L + couponId;
        return couponId;
    }


}
