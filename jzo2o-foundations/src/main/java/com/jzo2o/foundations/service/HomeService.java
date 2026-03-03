package com.jzo2o.foundations.service;

import com.jzo2o.foundations.model.domain.Serve;
import com.jzo2o.foundations.model.domain.ServeItem;
import com.jzo2o.foundations.model.dto.response.ServeAggregationSimpleResDTO;
import com.jzo2o.foundations.model.dto.response.ServeAggregationTypeSimpleResDTO;
import com.jzo2o.foundations.model.dto.response.ServeCategoryResDTO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 首页查询相关功能
 *
 * @author itcast
 * @create 2023/8/21 10:55
 **/
public interface HomeService {
    /**
     * 根据区域id获取服务图标信息
     *
     * @param regionId 区域id
     * @return 服务图标列表
     */
    List<ServeCategoryResDTO> queryServeIconCategoryByRegionIdCache(@Param("regionId") Long regionId);

    List<ServeAggregationTypeSimpleResDTO> queryServeTypeListByRegionId(Long regionId);


    List<ServeAggregationSimpleResDTO> listHotServe(Long regionId);

    Serve queryServeById(Long id);

    ServeItem queryServeItemById(Long serveItemId);
}
