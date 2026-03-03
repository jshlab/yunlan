package com.jzo2o.foundations.controller.inner;

import com.jzo2o.api.foundations.dto.response.ServeAggregationResDTO;
import com.jzo2o.foundations.service.IServeService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;

@RestController("innerServeController")
@RequestMapping("/inner/serve")
public class InnerServeController {
    @Resource
    private IServeService serveService;

    @GetMapping("/{id}")
    public ServeAggregationResDTO findById(@PathVariable("id") Long id) {
        return serveService.findServeDetailById(id);
    }
}
