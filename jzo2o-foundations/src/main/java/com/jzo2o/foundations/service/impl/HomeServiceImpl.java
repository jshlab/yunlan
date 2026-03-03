package com.jzo2o.foundations.service.impl;

import cn.hutool.core.collection.CollectionUtil;
import cn.hutool.core.util.ObjectUtil;
import com.jzo2o.common.expcetions.CommonException;
import com.jzo2o.foundations.constants.RedisConstants;
import com.jzo2o.foundations.enums.FoundationStatusEnum;
import com.jzo2o.foundations.mapper.RegionMapper;
import com.jzo2o.foundations.mapper.ServeItemMapper;
import com.jzo2o.foundations.mapper.ServeMapper;
import com.jzo2o.foundations.model.domain.Region;
import com.jzo2o.foundations.model.domain.Serve;
import com.jzo2o.foundations.model.domain.ServeItem;
import com.jzo2o.foundations.model.dto.response.ServeAggregationSimpleResDTO;
import com.jzo2o.foundations.model.dto.response.ServeAggregationTypeSimpleResDTO;
import com.jzo2o.foundations.model.dto.response.ServeCategoryResDTO;
import com.jzo2o.foundations.model.dto.response.ServeSimpleResDTO;
import com.jzo2o.foundations.service.HomeService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 首页查询相关功能
 *
 * @author itcast
 * @create 2023/8/21 10:57
 **/
@Slf4j
@Service
public class HomeServiceImpl implements HomeService {

    @Resource
    private ServeMapper serveMapper;
    @Resource
    private RegionMapper regionMapper;

    @Resource
    private ServeItemMapper serveItemMapper;



    /**
     * 小程序首页列表的查询显示
     *
     * @param regionId 区域id
     * @return
     */
    @Override
    //unless是解决的redis的缓存穿透问题  永久缓存解决redis缓存的击穿问题  设置过期时间是解决的redis的缓存雪崩问题
    @Caching(cacheable = {
            @Cacheable(value = RedisConstants.CacheName.SERVE_ICON, key = "#regionId",
                    cacheManager = RedisConstants.CacheManager.FOREVER, unless = "#result.size()==0"),//正常有数据永久缓存
            @Cacheable(value = RedisConstants.CacheName.SERVE_ICON, key = "#regionId",
                    cacheManager = RedisConstants.CacheManager.THIRTY_MINUTES, unless = "#result.size()>0"),//非正常空数据缓存30分钟
    })
    public List<ServeCategoryResDTO> queryServeIconCategoryByRegionIdCache(Long regionId) {
        //1.通过区域id查询区域数据
        Region region = regionMapper.selectById(regionId);
        //2.判断区域数据是否存在状态是否为启用如果不对则抛出异常
        if (ObjectUtil.isEmpty(region) || FoundationStatusEnum.ENABLE.getStatus() != region.getActiveStatus()) {
            throw new CommonException("区域状态不对 不允许查询");
        }
        //3.根据区域查询区域下的列表数据
        List<ServeCategoryResDTO> serveTypeList = serveMapper.findServeIconCategoryByRegionId(regionId);
        //4.判断区域下是否有列表数据如果没有则返回一个空的集合如果有则截取前面2个类型
        if (CollectionUtil.isEmpty(serveTypeList)) {
            return Collections.emptyList();
        }
        int length = serveTypeList.size() > 2 ? 2 : serveTypeList.size();
        List<ServeCategoryResDTO> listDTO = new ArrayList<>(serveTypeList.subList(0, length));
        //5.遍历每个类型然后从类型的服务项中截取前面的4个
        for (ServeCategoryResDTO dto : listDTO) {
            List<ServeSimpleResDTO> serveResDTOList = dto.getServeResDTOList();
            length = serveResDTOList.size() > 4 ? 4 : serveResDTOList.size();
            List<ServeSimpleResDTO> subList = new ArrayList<>(serveResDTOList.subList(0, length));
            dto.setServeResDTOList(subList);
        }
        //6.返回数据
        return listDTO;
    }

    @Override
    @Caching(cacheable = {
            @Cacheable(value = RedisConstants.CacheName.SERVE_TYPE, key = "#regionId",
                    cacheManager = RedisConstants.CacheManager.FOREVER, unless = "#result.size()==0"),//正常有数据永久缓存
            @Cacheable(value = RedisConstants.CacheName.SERVE_TYPE, key = "#regionId",
                    cacheManager = RedisConstants.CacheManager.THIRTY_MINUTES, unless = "#result.size()>0"),//非正常空数据缓存30分钟
    })
    public List<ServeAggregationTypeSimpleResDTO> queryServeTypeListByRegionId(Long regionId) {
        //1.校验当前城市是否为启用状态
        Region region = regionMapper.selectById(regionId);
        if (ObjectUtil.equal(region.getActiveStatus(), FoundationStatusEnum.DISABLE.getStatus())) {
            return Collections.emptyList();
        }
        //2.根据城市编码查询服务对应的服务分类  serve  serve_type serve_item
        List<ServeAggregationTypeSimpleResDTO> list = serveMapper.findServeTypeByRegionId(regionId);
        if (ObjectUtil.isEmpty(list)) {
            return Collections.emptyList();
        }
        return list;
    }

    @Override
    @Caching(cacheable = {
            @Cacheable(value = RedisConstants.CacheName.HOT_SERVE, key = "#regionId",
                    cacheManager = RedisConstants.CacheManager.FOREVER, unless = "#result.size()==0"),//正常有数据永久缓存
            @Cacheable(value = RedisConstants.CacheName.HOT_SERVE, key = "#regionId",
                    cacheManager = RedisConstants.CacheManager.THIRTY_MINUTES, unless = "#result.size()>0"),//非正常空数据缓存30分钟
    })
    public List<ServeAggregationSimpleResDTO> listHotServe(Long regionId) {
        //1.校验当前城市是否为启用状态
        Region region = regionMapper.selectById(regionId);
        if (ObjectUtil.equal(region.getActiveStatus(), FoundationStatusEnum.DISABLE.getStatus())) {
            return Collections.emptyList();
        }
        //2.根据城市编码查询热门服务  信息来源于两张表：serve_item、serve
        List<ServeAggregationSimpleResDTO> list = serveMapper.findHotServeListByRegionId(regionId);
        if (ObjectUtil.isEmpty(list)) {
            return Collections.emptyList();
        }
        return list;
    }

    @Override
    public Serve queryServeById(Long id) {
        return serveMapper.selectById(id);
    }

    @Override
    public ServeItem queryServeItemById(Long serveItemId) {
        return serveItemMapper.selectById(serveItemId);
    }


}
