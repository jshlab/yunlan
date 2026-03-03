package com.jzo2o.market.controller.operation;

import com.jzo2o.common.model.PageResult;
import com.jzo2o.market.model.dto.request.ActivityQueryForPageReqDTO;
import com.jzo2o.market.model.dto.request.ActivitySaveReqDTO;
import com.jzo2o.market.model.dto.response.ActivityInfoResDTO;
import com.jzo2o.market.service.IActivityService;
import io.swagger.annotations.ApiImplicitParam;
import io.swagger.annotations.ApiOperation;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;

@RestController("activityController")
@RequestMapping("/operation/activity")
public class ActivityController {

    @Resource
    private IActivityService activityService;

    /**
     * 新增优惠券  修改优惠券
     * @param activitySaveReqDTO
     */
    @PostMapping("/save")
    @ApiOperation("新增优惠券")
    public void add(@RequestBody ActivitySaveReqDTO activitySaveReqDTO){
        activityService.add(activitySaveReqDTO);
    }

    /**
     * 分页查询优惠券
     * @param activityQueryForPageReqDTO
     * @return
     */
    @GetMapping("/page")
    @ApiOperation("分页查询优惠券")
    public PageResult<ActivityInfoResDTO> page(ActivityQueryForPageReqDTO activityQueryForPageReqDTO){
        return activityService.pageQuery(activityQueryForPageReqDTO);
    }

    /**
     * 根据id查询优惠券信息
     * @param id
     * @return
     */
    @GetMapping("/{id}")
    @ApiOperation("根据id查询优惠券信息")
    @ApiImplicitParam(name = "id", value = "活动id", required = true, dataTypeClass = Long.class)
    public ActivityInfoResDTO findById(@PathVariable("id") Long id){
        return activityService.findById(id);
    }

    @PostMapping("/revoke/{id}")
    @ApiOperation("活动撤销")
    @ApiImplicitParam(name = "id", value = "活动id", required = true, dataTypeClass = Long.class)
    public void revoke(@PathVariable("id") Long id){
        activityService.revoke(id);
    }



}
