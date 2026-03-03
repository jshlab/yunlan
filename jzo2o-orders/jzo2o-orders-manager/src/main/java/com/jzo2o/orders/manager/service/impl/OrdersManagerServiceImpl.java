package com.jzo2o.orders.manager.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.db.DbRuntimeException;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.OrderItem;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.jzo2o.api.customer.dto.response.AddressBookResDTO;
import com.jzo2o.api.foundations.ServeApi;
import com.jzo2o.api.foundations.dto.response.ServeAggregationResDTO;
import com.jzo2o.api.market.dto.request.CouponUseBackReqDTO;
import com.jzo2o.api.market.dto.request.CouponUseReqDTO;
import com.jzo2o.api.market.dto.response.AvailableCouponsResDTO;
import com.jzo2o.api.market.dto.response.CouponUseResDTO;
import com.jzo2o.api.orders.dto.request.OrderCancelReqDTO;
import com.jzo2o.api.orders.dto.response.OrderResDTO;
import com.jzo2o.api.orders.dto.response.OrderSimpleResDTO;
import com.jzo2o.api.trade.NativePayApi;
import com.jzo2o.api.trade.TradingApi;
import com.jzo2o.api.trade.dto.request.NativePayReqDTO;
import com.jzo2o.api.trade.dto.response.NativePayResDTO;
import com.jzo2o.api.trade.dto.response.TradingResDTO;
import com.jzo2o.api.trade.enums.PayChannelEnum;
import com.jzo2o.api.trade.enums.TradingStateEnum;
import com.jzo2o.common.constants.UserType;
import com.jzo2o.common.enums.EnableStatusEnum;
import com.jzo2o.common.expcetions.CommonException;
import com.jzo2o.common.expcetions.DBException;
import com.jzo2o.common.model.CurrentUserInfo;
import com.jzo2o.common.model.msg.TradeStatusMsg;
import com.jzo2o.common.utils.DateUtils;
import com.jzo2o.common.utils.NumberUtils;
import com.jzo2o.common.utils.ObjectUtils;
import com.jzo2o.mvc.utils.UserContext;
import com.jzo2o.orders.base.config.OrderStateMachine;
import com.jzo2o.orders.base.enums.OrderPayStatusEnum;
import com.jzo2o.orders.base.enums.OrderRefundStatusEnum;
import com.jzo2o.orders.base.enums.OrderStatusChangeEventEnum;
import com.jzo2o.orders.base.enums.OrderStatusEnum;
import com.jzo2o.orders.base.mapper.OrdersMapper;
import com.jzo2o.orders.base.model.domain.Orders;
import com.jzo2o.orders.base.model.domain.OrdersCanceled;
import com.jzo2o.orders.base.model.domain.OrdersRefund;
import com.jzo2o.orders.base.model.dto.OrderSnapshotDTO;
import com.jzo2o.orders.base.model.dto.OrderUpdateStatusDTO;
import com.jzo2o.orders.base.service.IOrdersCommonService;
import com.jzo2o.orders.manager.handler.OrdersHandler;
import com.jzo2o.orders.manager.model.dto.OrderCancelDTO;
import com.jzo2o.orders.manager.model.dto.request.OrdersPayReqDTO;
import com.jzo2o.orders.manager.model.dto.request.PlaceOrderReqDTO;
import com.jzo2o.orders.manager.model.dto.response.OrdersPayResDTO;
import com.jzo2o.orders.manager.model.dto.response.PlaceOrderResDTO;
import com.jzo2o.orders.manager.porperties.TradeProperties;
import com.jzo2o.orders.manager.service.IOrdersCanceledService;
import com.jzo2o.orders.manager.service.IOrdersManagerService;
import com.jzo2o.orders.manager.service.IOrdersRefundService;
import com.jzo2o.orders.manager.service.client.CustomerClient;
import com.jzo2o.orders.manager.service.client.FoundationClient;
import com.jzo2o.orders.manager.service.client.MarketClient;
import io.seata.spring.annotation.GlobalTransactional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static com.jzo2o.orders.base.constants.FieldConstants.SORT_BY;
import static com.jzo2o.orders.base.constants.RedisConstants.RedisKey.ORDERS;

/**
 * <p>
 * 订单表 服务实现类
 * </p>
 *
 * @author itcast
 * @since 2023-07-10
 */
@Slf4j
@Service
public class OrdersManagerServiceImpl extends ServiceImpl<OrdersMapper, Orders> implements IOrdersManagerService {

    @Resource
    //private AddressBookApi addressBookApi;
    private CustomerClient customerClient;

    @Resource
    private RedisTemplate<String, Long> redisTemplate;

    @Resource
    //private ServeApi serveApi;
    private FoundationClient foundationClient;

    @Resource
    private OrdersManagerServiceImpl owner;

    @Resource
    private TradeProperties tradeProperties;

    @Resource
    private NativePayApi nativePayApi;

    @Resource
    private TradingApi tradingApi;

    @Resource
    private IOrdersCanceledService ordersCanceledService;

    @Resource
    private IOrdersCommonService ordersCommonService;

    @Resource
    private IOrdersRefundService ordersRefundService;

    @Resource
    private OrdersHandler ordersHandler;

    //状态机
    @Resource
    private OrderStateMachine orderStateMachine;

    @Resource
    private ServeApi serveApi;

    @Resource
    private MarketClient marketClient;


    @Override
    public List<Orders> batchQuery(List<Long> ids) {
        LambdaQueryWrapper<Orders> queryWrapper = Wrappers.<Orders>lambdaQuery().in(Orders::getId, ids).ge(Orders::getUserId, 0);
        return baseMapper.selectList(queryWrapper);
    }

    @Override
    public Orders queryById(Long id) {
        return baseMapper.selectById(id);
    }

    /**
     * 滚动分页查询
     *
     * @param currentUserId 当前用户id
     * @param ordersStatus  订单状态，0：待支付，100：派单中，200：待服务，300：服务中，400：待评价，500：订单完成，600：已取消，700：已关闭
     * @param sortBy        排序字段
     * @return 订单列表
     */
    @Override
    public List<OrderSimpleResDTO> consumerQueryList(Long currentUserId, Integer ordersStatus, Long sortBy) {
        //1.构件查询条件
        LambdaQueryWrapper<Orders> queryWrapper = Wrappers.<Orders>lambdaQuery()
                .eq(ObjectUtils.isNotNull(ordersStatus), Orders::getOrdersStatus, ordersStatus)
                .eq(Orders::getUserId, currentUserId)
                .eq(Orders::getDisplay, EnableStatusEnum.ENABLE.getStatus())
                .lt(ObjectUtils.isNotNull(sortBy), Orders::getSortBy, sortBy)  //放到最后
                .select(Orders::getId); //设置当前的查询只查询id字段  投影查询

        Page<Orders> queryPage = new Page<>();
        queryPage.addOrder(OrderItem.desc(SORT_BY));
        queryPage.setSearchCount(false);

        //2.查询订单列表(实际上orders里面只会有id属性的值)
        Page<Orders> ordersPage = baseMapper.selectPage(queryPage, queryWrapper);
        List<Orders> records = ordersPage.getRecords();
        //3.通过list集合获取所有集合的id  idList  10个数据
        List<Long> idList = records.stream().map(o -> o.getId()).collect(Collectors.toList());
        List<Object> ids = new ArrayList<>(idList.size());
        for (int i = 0; i < idList.size(); i++) {
            ids.add(idList.get(i));
        }
        //4.通过id到redis的hash结构中查询某一个用户的信息信息如果全部到查询到了则直接返回如果部分id查询不到缓存结果则从mysql的查询然后添加到缓存
        String redisKey = String.format(ORDERS, currentUserId);
        List<Object> jsonList = redisTemplate.opsForHash().multiGet(redisKey, ids);
        List<Long> subIdsList = new ArrayList<>();
        List<OrderSimpleResDTO> dtoList = new ArrayList<>();
        if(ObjectUtil.isNotEmpty(jsonList)&&jsonList.get(0)!=null){
            dtoList= jsonList.stream()
                    .map(o -> JSONUtil.toBean(o.toString(), OrderSimpleResDTO.class)).collect(Collectors.toList());
            //subIdsList 4个
            subIdsList = dtoList.stream().map(o -> o.getId()).collect(Collectors.toList());
        }

        //求两个集合的查缉
        idList.removeAll(subIdsList);
        //如果差集不为空 则查询数据库 并缓存
        if(CollUtil.isNotEmpty(idList)){
            //通过id查询所有订单的信息(聚簇索引)
            List<Orders> orders = batchQuery(idList);
            List<OrderSimpleResDTO> subDtoList = orders.stream().map(o -> {
                OrderSimpleResDTO orderSimpleResDTO = BeanUtil.copyProperties(o, OrderSimpleResDTO.class);
                //缓存
                redisTemplate.opsForHash().put(redisKey, orderSimpleResDTO.getId(), JSONUtil.toJsonStr(orderSimpleResDTO));
                return orderSimpleResDTO;
            }).collect(Collectors.toList());

            //合并数据
            dtoList.addAll(subDtoList);
        }
        return dtoList;

    }

    /**
     * 根据订单id查询
     *
     * @param id 订单id
     * @return 订单详情
     */
    @Override
    public OrderResDTO getDetail(Long id) {
        //Orders orders = queryById(id);

        //订单详情优化  编码实现
        //1.从快照中查询订单的数据
        String currentSnapshotCache = orderStateMachine.getCurrentSnapshotCache(String.valueOf(id));
        //2.把查询到的json数据转换为dto对象
        OrderSnapshotDTO orderSnapshotDTO = JSONUtil.toBean(currentSnapshotCache, OrderSnapshotDTO.class);
        //自动取消未支付的订单2  懒加载
        //3.使用情性更新的方式修改订单的状态（超时关闭订单）
        orderSnapshotDTO = cancelIfPayOvertime(orderSnapshotDTO);

        OrderResDTO orderResDTO = BeanUtil.toBean(orderSnapshotDTO, OrderResDTO.class);
        return orderResDTO;
    }

    /**
     * 使用情性更新的方式修改订单的状态（超时关闭订单）
     *
     * @param orderSnapshotDTO
     * @return
     */
    private OrderSnapshotDTO cancelIfPayOvertime(OrderSnapshotDTO orderSnapshotDTO) {
        //判断订单是否超时 如果没有超时则返回自己(订单未支付)
        if (orderSnapshotDTO.getCreateTime().isBefore(LocalDateTime.now().minusMinutes(15)) &&
                orderSnapshotDTO.getOrdersStatus() == OrderStatusEnum.NO_PAY.getStatus()) {
            if(orderSnapshotDTO.getTradingOrderNo()!=null){
                try {
                    //2.发起Feign请求查询支付服务 当前订单是否支付 如果是支付 则关闭订单
                    TradingResDTO tradingResDTO = tradingApi.findTradResultByTradingOrderNo(orderSnapshotDTO.getTradingOrderNo());
                    if (ObjectUtils.isNotEmpty(tradingResDTO) &&
                            tradingResDTO.getTradingState().getCode() == OrderPayStatusEnum.NO_PAY.getStatus()) {
                        return cancelOrders(orderSnapshotDTO);
                    }
                } catch (Exception e) {
                    return cancelOrders(orderSnapshotDTO);
                }
            }else{
                cancelOrders(orderSnapshotDTO);
            }

        }
        return orderSnapshotDTO;
    }

    /**
     * 抽取共同方法
     *
     * @param orderSnapshotDTO
     * @return
     */
    private OrderSnapshotDTO cancelOrders(OrderSnapshotDTO orderSnapshotDTO) {
        //取消订单
        OrderCancelReqDTO orderCancelReqDTO = new OrderCancelReqDTO();
        orderCancelReqDTO.setId(orderSnapshotDTO.getId());
        orderCancelReqDTO.setCancelReason("惰性更新 关闭超时的订单");
        cancel(orderCancelReqDTO);

        //从快照表中查询最新的数据
        String currentSnapshotCache = orderStateMachine.getCurrentSnapshotCache(String.valueOf(orderSnapshotDTO.getId()));

        return JSONUtil.toBean(currentSnapshotCache,OrderSnapshotDTO.class);
    }

    /**
     * 订单评价
     *
     * @param ordersId 订单id
     */
    @Override
    @Transactional
    public void evaluationOrder(Long ordersId) {
//        //查询订单详情
//        Orders orders = queryById(ordersId);
//
//        //构建订单快照
//        OrderSnapshotDTO orderSnapshotDTO = OrderSnapshotDTO.builder()
//                .evaluationTime(LocalDateTime.now())
//                .build();
//
//        //订单状态变更
//        orderStateMachine.changeStatus(orders.getUserId(), orders.getId().toString(), OrderStatusChangeEventEnum.EVALUATE, orderSnapshotDTO);
    }

    /**
     * 下单预约
     *
     * @param placeOrderReqDTO
     * @return
     */
    @Override
    @Transactional
    public PlaceOrderResDTO place(PlaceOrderReqDTO placeOrderReqDTO) {
        //1.参数校验如果不合法则抛出异常
        if (ObjectUtils.isEmpty(placeOrderReqDTO) || ObjectUtils.isEmpty(placeOrderReqDTO.getServeId())
                || ObjectUtils.isEmpty(placeOrderReqDTO.getAddressBookId())) {
            throw new CommonException("参数异常 请检查后提交");
        }
        //2.通过服务项的id发起Feign远程调用jzo2o-foundations获取服务项的数据
        //ServeItemResDTO itemResDTO = serveApi.findById(placeOrderReqDTO.getServeId());
        ServeAggregationResDTO serveResDTO = foundationClient.findById(placeOrderReqDTO.getServeId());
        //3.判断服务项数据是否异常如果异常则抛出异常
        if (ObjectUtils.isEmpty(serveResDTO)) {
            throw new CommonException("购买的服务项数据为空 请检查后重新购买");
        }
        //4.通过地址薄的id发起Feign请求调用jzo2o-customer获取地址信息
        //AddressBookResDTO addressBookResDTO = addressBookApi.detail(placeOrderReqDTO.getAddressBookId());
        AddressBookResDTO detail = customerClient.detail(placeOrderReqDTO.getAddressBookId());
        log.error("addressBookResDTO-->>", detail);

        //5.判断地址信息是否存在如果不存在则抛出异常
        if (ObjectUtils.isEmpty(detail)) {
            throw new CommonException("地址信息为空 请检查后重新购买");
        }
        //6.创建订单对象并对订单对象进行赋值
        Orders orders = new Orders();
        // id 订单id
        orders.setId(generateOrderId());
        // userId，从threadLocal获取当前登录用户的id，通过UserContextInteceptor拦截进行设置
        orders.setUserId(UserContext.currentUserId());
        //orders.setUserId(1L);
        // 服务id
        orders.setServeId(placeOrderReqDTO.getServeId());
        // 服务项id
        orders.setServeItemId(serveResDTO.getServeItemId());
        orders.setServeItemName(serveResDTO.getServeItemName());
        orders.setServeItemImg(serveResDTO.getServeItemImg());
        orders.setUnit(serveResDTO.getUnit());
        //服务类型信息
        orders.setServeTypeId(serveResDTO.getServeTypeId());
        orders.setServeTypeName(serveResDTO.getServeTypeName());
        // 订单状态
        orders.setOrdersStatus(OrderStatusEnum.NO_PAY.getStatus());
        // 支付状态，暂不支持，初始化一个空状态
        orders.setPayStatus(OrderPayStatusEnum.NO_PAY.getStatus());
        // 服务时间
        orders.setServeStartTime(placeOrderReqDTO.getServeStartTime());
        // 城市编码
        orders.setCityCode(serveResDTO.getCityCode());
        // 地理位置
        orders.setLon(detail.getLon());
        orders.setLat(detail.getLat());

        String serveAddress = new StringBuffer(detail.getProvince())
                .append(detail.getCity())
                .append(detail.getCounty())
                .append(detail.getAddress())
                .toString();
        orders.setServeAddress(serveAddress);
        // 联系人
        orders.setContactsName(detail.getName());
        orders.setContactsPhone(detail.getPhone());

        // 价格
        orders.setPrice(serveResDTO.getPrice());
        // 购买数量
        orders.setPurNum(NumberUtils.null2Default(placeOrderReqDTO.getPurNum(), 1));
        // 订单总金额 价格 * 购买数量
        orders.setTotalAmount(orders.getPrice().multiply(new BigDecimal(orders.getPurNum())));

        // 优惠金额 当前默认0
        orders.setDiscountAmount(BigDecimal.ZERO);
        // 实付金额 订单总金额 - 优惠金额
        orders.setRealPayAmount(NumberUtils.sub(orders.getTotalAmount(), orders.getDiscountAmount()));
        //排序字段,根据服务开始时间转为毫秒时间戳+订单后5位
        long sortBy = DateUtils.toEpochMilli(orders.getServeStartTime()) + orders.getId() % 100000;
        orders.setSortBy(sortBy);
        //7.保存订单信息到数据库
        if(ObjectUtil.isNotEmpty(placeOrderReqDTO.getCouponId())){
            //先核销优惠券 然后再下单
            return owner.addWithCoupon(orders,placeOrderReqDTO.getCouponId());
        }else{
            return owner.add(orders);
        }
    }

    //@Transactional
    @GlobalTransactional
    public PlaceOrderResDTO addWithCoupon(Orders orders, Long couponId) {
        CouponUseReqDTO couponUseReqDTO = new CouponUseReqDTO();
        couponUseReqDTO.setId(couponId);
        couponUseReqDTO.setOrdersId(orders.getId());
        couponUseReqDTO.setTotalAmount(orders.getTotalAmount());

        CouponUseResDTO use = marketClient.use(couponUseReqDTO);
        //修改订单实际支付的价格  DiscountAmount 优惠金额
        orders.setDiscountAmount(use.getDiscountAmount());
        BigDecimal realPayAmount = orders.getTotalAmount().subtract(orders.getDiscountAmount());
        orders.setRealPayAmount(realPayAmount);

        //保存订单
        return owner.add(orders);
    }


    @Transactional
    public PlaceOrderResDTO add(Orders orders) {
        boolean save = this.save(orders);
        if (!save) {
            throw new DBException("下单失败 请稍后重试");
        }
        //把订单交给状态机管理
        OrderSnapshotDTO orderSnapshotDTO = new OrderSnapshotDTO();
        Orders newOrders = baseMapper.selectById(orders);
        BeanUtil.copyProperties(newOrders,orderSnapshotDTO);
        orderStateMachine.start(orders.getUserId(),String.valueOf(orders.getId()),orderSnapshotDTO);

        return new PlaceOrderResDTO(orders.getId());
    }


    /**
     * 生成唯一的订单id 要求19为(yyMMdd+自增长的id)
     *
     * @return
     */
    private Long generateOrderId() {
        Long orderId = redisTemplate.opsForValue().increment("orderId", 1);
        orderId = DateUtils.getFormatDate(LocalDateTime.now(), "yyMMdd") * 10000000000000L + orderId;
        return orderId;
    }

    /**
     * 用户支付
     *
     * @param id
     * @param ordersPayReqDTO
     * @return
     */
    @Override
    public OrdersPayResDTO pay(Long id, OrdersPayReqDTO ordersPayReqDTO) {
        //1.参数校验
        if (ObjectUtils.isEmpty(ordersPayReqDTO) || ObjectUtils.isEmpty(id) ||
                ObjectUtils.isEmpty(ordersPayReqDTO.getTradingChannel())) {
            throw new CommonException("参数异常 请检查后提交");
        }
        //2.根据订单id 查询订单  判断订单是否存在 不存在抛出异常
        Orders orders = getById(id);
        if (ObjectUtils.isEmpty(orders)) {
            throw new CommonException("订单异常 请检查后提交");
        }
        //3.判断是否已经生成过二维码 如果已经生成过 就构建数据返回
        if (OrderPayStatusEnum.PAY_SUCCESS.getStatus() == orders.getPayStatus().intValue()
                && ObjectUtils.isNotEmpty(orders.getTradingOrderNo())) {
            OrdersPayResDTO ordersPayResDTO = new OrdersPayResDTO();
            BeanUtil.copyProperties(orders, ordersPayResDTO);
            ordersPayResDTO.setProductOrderNo(orders.getId());
            return ordersPayResDTO;
        } else {
            // 生成二维码
            return generateQrCode(orders, ordersPayReqDTO.getTradingChannel());
        }

    }

    /**
     * 生成二维码
     *
     * @param orders
     * @param tradingChannel
     * @return
     */
    private OrdersPayResDTO generateQrCode(Orders orders, PayChannelEnum tradingChannel) {
        //4.如果没有  就发起一个Feign请求 支付服务 生成二维码
        NativePayReqDTO nativePayDto = new NativePayReqDTO();
        // 商户号
        Long enterParseId = ObjectUtils.equals(tradingChannel, PayChannelEnum.ALI_PAY) ?
                tradeProperties.getAliEnterpriseId() : tradeProperties.getWechatEnterpriseId();
        nativePayDto.setEnterpriseId(enterParseId);
        //业务系统标识
        nativePayDto.setProductAppId("jzo2o.orders");
        //家政订单号
        nativePayDto.setProductOrderNo(orders.getId());
        //支付渠道
        nativePayDto.setTradingChannel(tradingChannel);
        //支付金额
        nativePayDto.setTradingAmount(orders.getRealPayAmount());
        //备注信息
        nativePayDto.setMemo(orders.getServeItemName());
        //判断是否切换支付渠道
        if (ObjectUtil.isNotEmpty(orders.getTradingChannel())
                && ObjectUtil.notEqual(orders.getTradingChannel(), tradingChannel.toString())) {
            nativePayDto.setChangeChannel(true);
        }
        NativePayResDTO tradingDTO = nativePayApi.createDownLineTrading(nativePayDto);

        if (ObjectUtils.isNotEmpty(tradingDTO)) {
            //5.更新订单的数据
            boolean flag = lambdaUpdate()
                    .eq(Orders::getId, orders.getId())
                    .set(Orders::getTradingOrderNo, tradingDTO.getTradingOrderNo())
                    .set(Orders::getTradingChannel, tradingDTO.getTradingChannel())
                    .update();
            if (!flag) {
                throw new DBException("更新订单异常");
            }
        }
        //6.构建数据返回
        OrdersPayResDTO ordersPayResDTO = new OrdersPayResDTO();
        BeanUtil.copyProperties(tradingDTO, ordersPayResDTO);
        return ordersPayResDTO;
    }



    /**
     * 查询支付结果
     * @param orderId 订单id
     * @return
     */

    @Override
    public OrdersPayResDTO getPayResultFromTradServer(Long orderId) {
        //1.判断参数 如果参数不合法 抛异常
        if (ObjectUtils.isEmpty(orderId)) {
            throw new CommonException("参数异常 请检查后提交");
        }
        //2.根据订单的id查询订单  如果订单为空 则抛异常
        Orders orders = getById(orderId);
        if (ObjectUtils.isEmpty(orders)) {
            throw new CommonException("订单异常 请稍后重试");
        }
        //3.判断订单的状态为未支付并且交易单号不为空 -->发起Feign请求 请求支付结果 -->如果查到数据的支付结果为已支付 则更新数据
        if (OrderPayStatusEnum.NO_PAY.getStatus() == orders.getPayStatus().intValue()
                && ObjectUtils.isNotEmpty(orders.getTradingOrderNo())) {
            TradingResDTO tradingOrderDTO = tradingApi.findTradResultByTradingOrderNo(orders.getTradingOrderNo());
            if (ObjectUtils.isNotEmpty(tradingOrderDTO) &&
                    OrderPayStatusEnum.PAY_SUCCESS.getStatus() == tradingOrderDTO.getTradingState().getCode()) {

                TradeStatusMsg tradeStatusMsg = TradeStatusMsg.builder()
                        .productOrderNo(orders.getId())
                        .tradingChannel(tradingOrderDTO.getTradingChannel())
                        .tradingOrderNo(tradingOrderDTO.getTradingOrderNo())
                        .statusCode(TradingStateEnum.YJS.getCode())
                        .transactionId(tradingOrderDTO.getTransactionId())
                        .build();
                owner.paySuccess(tradeStatusMsg);
            }
            OrdersPayResDTO ordersPayResDTO = new OrdersPayResDTO();
            BeanUtil.copyProperties(tradingOrderDTO, ordersPayResDTO);
            ordersPayResDTO.setPayStatus(tradingOrderDTO.getTradingState().getCode());
            return ordersPayResDTO;
        } else {
            //4.如果不满足条件 则直接构建数据返回
            OrdersPayResDTO ordersPayResDTO = new OrdersPayResDTO();
            BeanUtil.copyProperties(orders, ordersPayResDTO);
            ordersPayResDTO.setProductOrderNo(orders.getId());
            return ordersPayResDTO;
        }

    }
    /**
     * 支付成功  更新数据库的订单表和其他信息
     * 1.Feign请求和事务分开
     * 2.后面还行其他的场景要更新订单的状态
     * @param tradeStatusMsg 交易状态消息
     */
    @Override
    @Transactional
    public void paySuccess(TradeStatusMsg tradeStatusMsg) {
        //查询订单
        Orders orders = baseMapper.selectById(tradeStatusMsg.getProductOrderNo());
        if (ObjectUtil.isNull(orders)) {
            throw new CommonException("订单异常 请稍后重试");
        }
        //校验支付状态如果不是待支付状态则不作处理
        if (ObjectUtil.notEqual(OrderPayStatusEnum.NO_PAY.getStatus(), orders.getPayStatus())) {
            log.info("更新订单支付成功，当前订单:{}支付状态不是待支付状态", orders.getId());
            return;
        }
        //校验订单状态如果不是待支付状态则不作处理
        if (ObjectUtils.notEqual(OrderStatusEnum.NO_PAY.getStatus(), orders.getOrdersStatus())) {
            log.info("更新订单支付成功，当前订单:{}状态不是待支付状态", orders.getId());
        }

        //第三方支付单号校验
        if (ObjectUtil.isEmpty(tradeStatusMsg.getTransactionId())) {
            throw new CommonException("支付成功通知缺少第三方支付单号");
        }
       /*
       //更新订单的支付状态及第三方交易单号等信息
        boolean update = lambdaUpdate()
                .eq(Orders::getId, orders.getId())
                .set(Orders::getPayTime, LocalDateTime.now())//支付时间
                .set(Orders::getTradingOrderNo, tradeStatusMsg.getTradingOrderNo())//交易单号
                .set(Orders::getTradingChannel, tradeStatusMsg.getTradingChannel())//支付渠道
                .set(Orders::getTransactionId, tradeStatusMsg.getTransactionId())//第三方支付交易号
                .set(Orders::getPayStatus, OrderPayStatusEnum.PAY_SUCCESS.getStatus())//支付状态
                .set(Orders::getOrdersStatus, OrderStatusEnum.DISPATCHING.getStatus())//订单状态更新为派单中
                .update();
        if (!update) {
            log.info("更新订单:{}支付成功失败", orders.getId());
            throw new CommonException("更新订单" + orders.getId() + "支付成功失败");
        }
        */
        //修改订单的状态和支付的状态

        OrderSnapshotDTO orderSnapshotDTO = OrderSnapshotDTO.builder()
                .payTime(LocalDateTime.now())
                .tradingOrderNo(tradeStatusMsg.getTradingOrderNo())
                .tradingChannel(tradeStatusMsg.getTradingChannel())
                .thirdOrderId(tradeStatusMsg.getTransactionId())
                .build();

        orderStateMachine.changeStatus(orders.getUserId(),String.valueOf(orders.getId()),OrderStatusChangeEventEnum.PAYED,orderSnapshotDTO);
    }



    /**
     * 取消订单
     *
     * @param orderCancelReqDTO
     */
    @Override
    public void cancel(OrderCancelReqDTO orderCancelReqDTO) {
        //1.参数校验
        if (ObjectUtils.isEmpty(orderCancelReqDTO) || ObjectUtils.isEmpty(orderCancelReqDTO.getId())) {
            throw new CommonException("参数异常 请稍后重试");
        }
        //2.根据订单的id查询订单  如果不存在则抛出异常
        Orders orders = getById(orderCancelReqDTO.getId());
        if (ObjectUtils.isEmpty(orders)) {
            throw new CommonException("订单异常 请稍后重试");
        }
        //3.判断订单的状态 根据不同的状态 执行的不同的关闭逻辑
        OrderCancelDTO orderCancelDTO = new OrderCancelDTO();
        BeanUtil.copyProperties(orderCancelReqDTO, orderCancelDTO);
        orderCancelDTO.setCurrentUserType(UserContext.currentUser().getUserType());
        orderCancelDTO.setCurrentUserId(UserContext.currentUser().getId());
        orderCancelDTO.setCurrentUserName(UserContext.currentUser().getName());

        if (OrderPayStatusEnum.NO_PAY.getStatus() == orders.getPayStatus().intValue()) {
            //取消订单 返回优惠券
            owner.returnCouponByCancelOrder(orderCancelDTO.getId());
            //未支付订单  (操作两张表)
            owner.cancelByNoPay(orderCancelDTO);
        } else if (OrderPayStatusEnum.PAY_SUCCESS.getStatus() == orders.getPayStatus().intValue()) {
            //取消订单 返回优惠券
            owner.returnCouponByCancelOrder(orderCancelDTO.getId());
            //已支付 (操作三张表)
            orderCancelDTO.setTradingOrderNo(orders.getTradingOrderNo());
            orderCancelDTO.setRealPayAmount(orders.getRealPayAmount());
            OrdersRefund ordersRefund = owner.cancelByDispatching(orderCancelDTO);
            ordersHandler.requestRefundNewThread(ordersRefund.getId());
        } else {
            throw new CommonException("订单状态不对 不需要取消");
        }
    }


    /**
     * 取消订单  返回优惠券
     */
    private void returnCouponByCancelOrder(Long id) {
        CouponUseBackReqDTO couponUseBackReqDTO = new CouponUseBackReqDTO();
        //couponUseBackReqDTO.setId();
        couponUseBackReqDTO.setOrdersId(id);
        couponUseBackReqDTO.setUserId(UserContext.currentUserId());

        marketClient.useBack(couponUseBackReqDTO);

    }



    /**
     * 操作未支付的订单
     *
     * @param orderCancelDTO
     */
    @Transactional
    public void cancelByNoPay(OrderCancelDTO orderCancelDTO) {
        //1.更新订单的状态
        lambdaUpdate()
                .eq(Orders::getId, orderCancelDTO.getId())
                .eq(Orders::getOrdersStatus, OrderStatusEnum.NO_PAY.getStatus())
                .set(Orders::getOrdersStatus, OrderStatusEnum.CANCELED.getStatus())
                .set(Orders::getPayStatus, 5)
                .update();

        OrderSnapshotDTO orderSnapshotDTO = new OrderSnapshotDTO();
        orderStateMachine.changeStatus(orderCancelDTO.getUserId(),
                String.valueOf(orderCancelDTO.getId()),
                OrderStatusChangeEventEnum.CANCEL,
                orderSnapshotDTO);

        //处理定时任务 没有登录用户的问题
        if (UserContext.currentUser() == null) {
            CurrentUserInfo currentUserInfo = new CurrentUserInfo(1L, "超级管理员", null, UserType.SYSTEM);
            UserContext.set(currentUserInfo);
        }
        //2.新增取消记录表
        OrdersCanceled ordersCanceled = new OrdersCanceled();
        //取消人
        ordersCanceled.setCancellerId(UserContext.currentUser().getId());
        //取消人的名字
        ordersCanceled.setCancelerName(UserContext.currentUser().getName());
        //取消的类型
        ordersCanceled.setCancellerType(orderCancelDTO.getCurrentUserType());
        //取消时间
        ordersCanceled.setCancelTime(LocalDateTime.now());
        //取消原因
        ordersCanceled.setCancelReason(ordersCanceled.getCancelReason());
        //保存
        ordersCanceledService.save(ordersCanceled);
    }

    //派单中状态取消订单
    @Transactional(rollbackFor = Exception.class)
    public OrdersRefund cancelByDispatching(OrderCancelDTO orderCancelDTO) {
        //保存取消订单记录
        OrdersCanceled ordersCanceled = BeanUtil.toBean(orderCancelDTO, OrdersCanceled.class);
        ordersCanceled.setCancellerId(orderCancelDTO.getCurrentUserId());
        ordersCanceled.setCancelerName(orderCancelDTO.getCurrentUserName());
        ordersCanceled.setCancellerType(orderCancelDTO.getCurrentUserType());
        ordersCanceled.setCancelTime(LocalDateTime.now());
        ordersCanceledService.save(ordersCanceled);
        //更新订单状态为关闭订单
        OrderUpdateStatusDTO orderUpdateStatusDTO = OrderUpdateStatusDTO.builder().id(orderCancelDTO.getId())
                .originStatus(OrderStatusEnum.DISPATCHING.getStatus())
                .targetStatus(OrderStatusEnum.CLOSED.getStatus())
                .refundStatus(OrderRefundStatusEnum.REFUNDING.getStatus())//退款状态为退款中
                .build();
        int result = ordersCommonService.updateStatus(orderUpdateStatusDTO);
        if (result <= 0) {
            throw new DbRuntimeException("待服务订单关闭事件处理失败");
        }
        //添加退款记录
        OrdersRefund ordersRefund = new OrdersRefund();
        ordersRefund.setId(orderCancelDTO.getId());
        ordersRefund.setTradingOrderNo(orderCancelDTO.getTradingOrderNo());
        ordersRefund.setRealPayAmount(orderCancelDTO.getRealPayAmount());
        ordersRefundService.save(ordersRefund);
        return ordersRefund;
    }

    /**
     * 自动取消超时的订单1
     *
     * @param count 数量
     * @return
     */
    @Override
    public List<Orders> queryOverTimePayOrdersListByCount(Integer count) {
        List<Orders> list = lambdaQuery()
                .eq(Orders::getOrdersStatus, OrderStatusEnum.NO_PAY.getStatus())  //未支付的订单
                .lt(Orders::getCreateTime, LocalDateTime.now().minusMinutes(15)) //查询15分钟之前下的订单
                .last("limit " + count) //设置查询条数  (一定要添加空格)
                .list();
        return list;
    }

    /**
     * 根据服务的id和数量计算订单金额然后通过Feign请求优惠卷服务查询可用的优惠卷
     * @param serveId
     * @param purNum
     * @return
     */
    @Override
    public List<AvailableCouponsResDTO> getCoupons(Long serveId, Integer purNum) {
        //1.根据服务的id查询服务数据(服务的金额)
        ServeAggregationResDTO aggregationResDTO = serveApi.findById(serveId);
        //2.判断服务是否为空 如果为空则抛出异常
        if(ObjectUtil.isEmpty(aggregationResDTO)){
            throw new CommonException("服务器异常 请稍后重试");
        }
        //3.根据服务的单价和数量计算出订单的金额
        BigDecimal totalMoney = aggregationResDTO.getPrice().multiply(new BigDecimal(purNum));
        //4.通过Feign请求调用优惠券服务 查询可用的优惠券
        List<AvailableCouponsResDTO> list = marketClient.getAvailable(totalMoney);
        return list;
    }

}
