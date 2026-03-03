package com.jzo2o.foundations.handler;

import com.xxl.job.core.handler.annotation.XxlJob;
import org.springframework.stereotype.Component;

@Component
public class DemoHandler {

    @XxlJob(value = "demo")
    public void demo(){
        System.out.println("invoked....");
    }
}
