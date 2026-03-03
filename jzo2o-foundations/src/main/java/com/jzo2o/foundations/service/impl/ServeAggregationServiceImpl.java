package com.jzo2o.foundations.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.ObjectUtil;
import co.elastic.clients.elasticsearch._types.SortOptions;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch.core.SearchRequest;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import com.jzo2o.es.core.ElasticSearchTemplate;
import com.jzo2o.es.utils.SearchResponseUtils;
import com.jzo2o.foundations.model.domain.ServeAggregation;
import com.jzo2o.foundations.model.dto.response.ServeSimpleResDTO;
import com.jzo2o.foundations.service.ServeAggregationService;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class ServeAggregationServiceImpl implements ServeAggregationService {

    @Resource
    private ElasticSearchTemplate elasticSearchTemplate;
    @Override
    public List<ServeSimpleResDTO> findServeList(String cityCode, Long serveTypeId, String keyword) {
        //2.创建SearchRequest对象
        SearchRequest.Builder builder = new SearchRequest.Builder();//获取构建者对象
        //3.创建搜索的条件
        builder.query(query->query.bool(bool->{
            bool.must(must->{
                //增加区域编码的查询条件
                must.term(term->term.field("city_code").value(cityCode));
                if(ObjectUtil.isNotEmpty(keyword)){
                    must.multiMatch(mult->mult.query(keyword).fields("serve_item_name","serve_type_name"));
                }
                return must;
            });
            return bool;
        }));
        //4.设置排序字段
        List<SortOptions> sortOptions = new ArrayList<>();
        sortOptions.add(SortOptions.of(sortOption->sortOption.field(field->field.field("serve_item_sort_num").order(SortOrder.Asc))));
        builder.sort(sortOptions);
        SearchRequest request = builder.build();

        //1.先编写搜索的代码
        SearchResponse<ServeAggregation> response = elasticSearchTemplate.opsForDoc().search(request, ServeAggregation.class);
        //5.判断并解析结果
        if(SearchResponseUtils.isSuccess(response)){
            List<ServeAggregation> list = response.hits().hits().stream().map(hit -> {
                ServeAggregation source = hit.source();
                return source;
            }).collect(Collectors.toList());
            List<ServeSimpleResDTO> result = BeanUtil.copyToList(list, ServeSimpleResDTO.class);
            return result;
        }
       return new ArrayList<>();
    }
}
