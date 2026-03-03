package com.jzo2o.foundations.handler;

import cn.hutool.core.util.ObjectUtil;
import com.jzo2o.api.foundations.dto.response.RegionSimpleResDTO;
import com.jzo2o.foundations.constants.RedisConstants;
import com.jzo2o.foundations.service.HomeService;
import com.jzo2o.foundations.service.IRegionService;
import com.xxl.job.core.handler.annotation.XxlJob;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.List;

@Component
@Slf4j
public class SpringCacheSyncHandler {

    @Resource
    private RedisTemplate redisTemplate;

    @Resource
    private IRegionService regionService;

    @Resource
    private HomeService homeService;

    @XxlJob(value = "activeRegionCacheSync")
    public void activeRegionCacheSync(){
        //1.线删除redis缓存
        log.info(">>>>>>>>开始进行缓存同步，更新已启用区域");
        String key = RedisConstants.CacheName.JZ_CACHE + "::ACTIVE_REGIONS";
        redisTemplate.delete(key);

        //2.查询 并添加到redis中
        regionService.queryActiveRegionListCache();
        //3.查询所有启用的城市
        List<RegionSimpleResDTO> regionList = regionService.queryActiveRegionList();
        //4.遍历每一个城市 然后删除缓存数据
        if(ObjectUtil.isNotEmpty(regionList) && regionList.size()>0){
            for (RegionSimpleResDTO dto : regionList) {
                redisTemplate.delete("JZ_CACHE:SERVE_ICON::"+dto.getId());
                //服务类型的删除
                redisTemplate.delete(RedisConstants.CacheName.SERVE_TYPE+"::"+ dto.getId());
                //热点服务列表的删除
                redisTemplate.delete(RedisConstants.CacheName.HOT_SERVE+"::"+dto.getId());
                //5.调用queryServeIconCategoryByRegionIdCache缓存数据
                homeService.queryServeIconCategoryByRegionIdCache(dto.getId());
                //服务类型的查询(增加)queryServeTypeListByRegionId
                homeService.queryServeTypeListByRegionId(dto.getId());
                //服务热点数据列表的查询 listHotServe
                homeService.listHotServe(dto.getId());

            }
        }

        log.info(">>>>>>>>更新已启用区域完成");
    }
}
