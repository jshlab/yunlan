package com.jzo2o.market.service;

import com.jzo2o.redis.utils.RedisSyncQueueUtils;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import javax.annotation.Resource;
import java.util.Arrays;
import java.util.List;

import static com.jzo2o.market.constants.RedisConstants.RedisKey.*;

/**
 * @author Mr.M
 * @version 1.0
 * @description TODO
 * @date 2023/10/13 16:28
 */
@SpringBootTest
@Slf4j
public class RedisLuaTest {


    @Resource(name = "redisTemplate")
    RedisTemplate redisTemplate;

    @Resource(name = "lua_test01")
    DefaultRedisScript script;

    @Resource(name = "seizeCouponScript")
    private DefaultRedisScript seizeCouponScript;

    //测试lua
    @Test
    public void test_luafirst() {
        //参数1：key ,key1:test_key01  key2:test_key02
        List<String> keys = Arrays.asList("test_key01", "test_key02");
        //参数2：传入lua脚本的参数,"field1","aa","field2", "bb"
        Object result = redisTemplate.execute(script, keys, "field1", "aa", "field2", "bb");
        log.info("执行结果:{}", result);
    }

    @Test
    public void test_luafirst2() {
        //参数1：key ,key1:test_key01
        List<String> keys = Arrays.asList("test_key01{1}", "test_key02{1}");
        //参数2：传入lua脚本的参数,"field1","aa","field2", "bb"
        Object result = redisTemplate.execute(script, keys, "field1", "aa", "field2", "bb");
        log.info("执行结果:{}", result);
    }

    @Test
    public void test_seizeCouponScriptLua() {
        //argv：抢券活动id
        long activityId = 1836668209294548993L;
        // argv: 用户id
        Long userId = 1831986237024530432L;
        int index = 3;
        // 同步队列redisKey
        String couponSeizeSyncRedisKey = RedisSyncQueueUtils.getQueueRedisKey(COUPON_SEIZE_SYNC_QUEUE_NAME, index);
        // 资源库存redisKey
        String resourceStockRedisKey = String.format(COUPON_RESOURCE_STOCK, index);
        // 抢券成功列表
        String couponSeizeListRedisKey = String.format(COUPON_SEIZE_LIST,activityId, index);

        List<String> list = Arrays.asList(couponSeizeSyncRedisKey, resourceStockRedisKey, couponSeizeListRedisKey);
        Object result = redisTemplate.execute(seizeCouponScript, list, activityId, userId);
        log.info("执行结果:{}", result);
    }

}

