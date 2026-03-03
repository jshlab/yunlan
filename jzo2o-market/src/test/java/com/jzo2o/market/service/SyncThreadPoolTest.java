package com.jzo2o.market.service;


import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;

import javax.annotation.Resource;
import java.util.Map;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@SpringBootTest
@Slf4j
public class SyncThreadPoolTest {
    @Resource(name="syncThreadPool")
    private ThreadPoolExecutor threadPoolExecutor;

    @Resource
    private RedisTemplate redisTemplate;

    @Resource
    private RedissonClient redissonClient;


    public class RunnableSimple implements Runnable{
        private int index;
        public RunnableSimple(int index){
            this.index=index;
        }

        /**
         * 分布式锁的实现
         */
        @Override
        public void run() {
            // 创建Redisson客户端
            String queue = String.format("QUEUE:COUPON:SEIZE:SYNC:{%s}", index);
            String lockName = String.format("Lock:QUEUE:coUPON:SEIZE:SYNC:{%s}",index);
            // 获取名为myLock的分布式锁实例，通过此实例进行加锁、解锁
            RLock lock = redissonClient.getLock(lockName);
            try {
                // 尝试获取锁，最多等待3秒，持锁时间为5秒
                boolean isLockAcquired = lock.tryLock(3, 5, TimeUnit.SECONDS);
                if (isLockAcquired) {
                    // 获取锁成功，执行业务逻辑
                    log.error("{} 号队列的任务执行了 , 线程id为: {}",index,Thread.currentThread().getId());
                    //获取数据
                    getData(queue);
                    TimeUnit.SECONDS.sleep(3);
                } else {
                    // 获取锁失败，处理相应逻辑
                    log.info("!!!!!!{}获取{}队列的锁失败",Thread.currentThread().getId(),queue);
                }
            } catch (InterruptedException e) {
                // 处理中断异常
            } finally {
                // 释放锁
                if(null!=lock && lock.isLocked()){
                    lock.unlock();
                }
            }
        }
    }

    //从指定的队列中读取数据hash（key-vaLue的数据）k：用户idv：活动id
    private void getData(String queue) {
        Cursor<Map.Entry<String,Object>> cursor = null;
        try {
            //游标：通过游标我们就可以动态的获取到hash中的某几个数据redis（keys*keysa*keys*a）
            ScanOptions options = ScanOptions.scanOptions()
                    .count(10)
                    .build();
            cursor = redisTemplate.opsForHash().scan(queue, options);
            cursor.stream().map(item->{
                String key = item.getKey();
                Object value = item.getValue();
                log.info("{} --> {}",key,value);
                return item;
            }).collect(Collectors.toList());
        } catch (Exception e) {
            throw new RuntimeException(e);
        } finally {
            if(cursor!=null){
                cursor.close();
            }
        }
    }


    @Test
    public void test_threadPool() throws InterruptedException {
        for (int i = 0; i < 10; i++) {
            threadPoolExecutor.execute(new RunnableSimple(i));
        }
        //Thread.sleep(3000);延迟三秒，线程池的线程执行任务后空闲下来
        for (int i = 10; i < 20; i++) {
            threadPoolExecutor.execute(new RunnableSimple(i));
        }
        //主线程休眠一定的时间防止程序结束
        Thread.sleep(60);
    }

    @Test
    public void test_lock() throws InterruptedException {
        threadPoolExecutor.execute(new RunnableSimple(4));
        //Thread.sleep(3000);//延迟两秒，线程池的线程执行任务后空闲下来
        threadPoolExecutor.execute(new RunnableSimple(4));
        //延迟一定的时间避免程序结束
        Thread.sleep(60);
    }



}
