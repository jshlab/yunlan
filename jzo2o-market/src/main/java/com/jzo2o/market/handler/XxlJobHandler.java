package com.jzo2o.market.handler;

import cn.hutool.core.util.ObjectUtil;
import com.jzo2o.market.service.IActivityService;
import com.jzo2o.market.service.ICouponService;
import com.jzo2o.redis.properties.RedisSyncProperties;
import com.jzo2o.redis.sync.SyncManager;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.Map;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Component
@Slf4j
public class XxlJobHandler {

    @Resource
    private SyncManager syncManager;

    @Resource
    private IActivityService activityService;

    @Resource
    private ICouponService couponService;

    @Resource(name = "syncThreadPool")
    private ThreadPoolExecutor threadPoolExecutor;

    @Resource
    private RedisSyncProperties redisSyncProperties;

    @Resource
    private RedissonClient redissonClient;

    @Resource
    private RedisTemplate redisTemplate;


    /**
     * 活动状态修改，
     * 1.活动进行中状态修改
     * 2.活动已失效状态修改
     * 1分钟一次
     */
    @XxlJob("updateActivityStatus")
    public void updateActivityStatus() {
        log.info("定时修改活动状态...");
        try {
            activityService.updateStatus();
        } catch (Exception e) {
            e.printStackTrace();
        }

    }

    /**
     * 已领取优惠券自动过期任务
     */
    @XxlJob("processExpireCoupon")
    public void processExpireCoupon() {
        log.info("已领取优惠券自动过期任务...");
        try {
            couponService.processExpireCoupon();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * 活动预热，整点预热
     *
     */
    @XxlJob("activityPreheat")
    public void activityPreHeat() {
        log.info("优惠券活动定时预热...");
        try {
            activityService.preHeat();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * 抢券同步队列
     * 10秒一次
     */
    @XxlJob("seizeCouponSyncJob")
    public void seizeCouponSyncJob() {
        for (int i = 0; i < redisSyncProperties.getQueueNum(); i++) {
            //提交线程的任务
            threadPoolExecutor.execute(new CouponSyncJob(i));
        }
    }
    private class CouponSyncJob implements Runnable{
        private Integer index;
        private CouponSyncJob(Integer index){
            this.index=index;
        }
        @Override
        public void run() {
            String queue = String.format("QUEUE:COUPON:SEIZE:SYNC:{%s}", index);
            String lockName = String.format("Lock:QUEUE:coUPON:SEIZE:SYNC:{%s}",index);
            //创建分布式锁对象
            RLock lock = redissonClient.getLock(lockName);
            try {
                //真正获取锁对象
                boolean isLockAcquire = lock.tryLock(3, -1, TimeUnit.SECONDS);
                if(isLockAcquire){
                    // 获取锁成功，执行业务逻辑
                    log.info("{}，{}获取分布式锁成功",Thread.currentThread().getId(),queue);
                    getAndSyncData(queue);
                }else{
                    // 获取锁失败，处理相应逻辑
                    log.error("!!!!!!{}获取{}队列的锁失败",Thread.currentThread().getId(),queue);
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            } finally {
                if(null!=lock && lock.isLocked()){
                    lock.unlock();
                }
            }
        }
    }

    /**
     * 获取同步数据
     * @param queue
     */
    private void getAndSyncData(String queue) {
        ScanOptions options = ScanOptions.scanOptions()
                .count(10)
                .build();
        Cursor<Map.Entry<String,Object>> cursor = redisTemplate.opsForHash().scan(queue, options);

        if(ObjectUtil.isNotEmpty(cursor)){
            cursor.stream().map(item->{
                Long userId = Long.parseLong(item.getKey());
                Long activityId = Long.parseLong(item.getValue().toString());
                log.error("{} -----> {}",userId,activityId);
                //同步数据
                activityService.syncData(userId,activityId);
                //3.删除同步hash中的记录
                redisTemplate.opsForHash().delete(queue,userId);
                return item;
            }).collect(Collectors.toList());
            cursor.close();
        }
    }
}
