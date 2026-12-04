package com.hwservice.copilot.config;

import com.hwservice.copilot.ai.port.AiPorts.DecisionAgent;
import com.hwservice.copilot.ai.port.AiPorts.ImageAnalyzer;
import com.hwservice.copilot.ai.port.AiPorts.JevClient;
import com.hwservice.copilot.cases.CaseRepository;
import com.hwservice.copilot.cases.CaseService;
import com.hwservice.copilot.sampledata.SampleDataRepository;
import tools.jackson.databind.json.JsonMapper;
import com.hwservice.copilot.image.ImageService;
import com.hwservice.copilot.pipeline.CasePipeline;
import com.hwservice.copilot.routing.Router;
import com.hwservice.copilot.rules.RulesEngine;
import com.hwservice.copilot.streaming.ProgressHub;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;

@Configuration
public class PipelineConfig {

    @Bean
    ImageService imageService(AppProperties props) {
        return new ImageService(props.dataPath());
    }

    @Bean(destroyMethod = "close")
    ProgressHub progressHub() {
        return new ProgressHub(15);
    }

    @Bean
    CasePipeline casePipeline(CaseRepository cases, ImageService images, ImageAnalyzer imageAnalyzer, JevClient jev,
                              DecisionAgent agent, RulesEngine rules, Router router, ProgressHub hub,
                              ExecutorService pipelineExecutor, BusinessDateProvider businessDate, AppProperties props) {
        return new CasePipeline(cases, images, imageAnalyzer, jev, agent, rules, router, hub, pipelineExecutor,
                businessDate, props);
    }

    @Bean
    CaseService caseService(CaseRepository cases, SampleDataRepository sample, ImageService images,
                            CasePipeline pipeline, ProgressHub hub, BusinessDateProvider businessDate, JsonMapper json) {
        return new CaseService(cases, sample, images, pipeline, hub, businessDate, json);
    }
}
