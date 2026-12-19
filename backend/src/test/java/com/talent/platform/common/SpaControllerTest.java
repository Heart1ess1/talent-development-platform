package com.talent.platform.common;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class SpaControllerTest {
  @ParameterizedTest
  @ValueSource(strings={"/login","/dashboard","/employee-directory","/location-reports","/leave-requests",
      "/station-responsibilities","/task-scoring","/tasks","/station-change-review","/dictionaries","/users","/profile","/my-portrait","/history-imports"})
  void singleSegmentRoutesForwardToTheSpaWhenOpenedOrRefreshed(String route) throws Exception {
    MockMvcBuilders.standaloneSetup(new SpaController()).build().perform(get(route))
        .andExpect(status().isOk()).andExpect(forwardedUrl("/index.html"));
  }

  @ParameterizedTest
  @ValueSource(strings={"/courses/manage","/courses/sessions","/courses/attendance","/courses/my","/courses/learning","/courses/materials",
      "/training-plans/manage","/training-plans/tasks","/training-plans/tracking",
      "/exams/my","/exams/daily","/exams/questions","/exams/papers","/exams/plans","/exams/daily-plans","/exams/results","/exams/results/history-imports",
      "/files/manage","/files/approvals","/files/my-requests","/files/download/token-1"})
  void courseExamFileAndPlanRoutesForwardToTheSpa(String route) throws Exception {
    MockMvcBuilders.standaloneSetup(new SpaController()).build().perform(get(route))
        .andExpect(status().isOk()).andExpect(forwardedUrl("/index.html"));
  }

  @ParameterizedTest
  @ValueSource(strings={"/evaluation/config/templates","/evaluation/config/adjustment-categories",
      "/evaluation/run","/evaluation/run/scoring","/evaluation/run/adjustments","/evaluation/run/assignments",
      "/evaluation/run/assignments/42","/evaluation/run/defenses",
      "/evaluation/results","/evaluation/results/adjustments","/evaluation/results/revisions",
      "/evaluation/my-tasks","/evaluation/my-adjustments",
      "/evaluation/assignments/9","/evaluation/defenses/quarter","/evaluation/results/history-imports"})
  void evaluationDeepRoutesForwardToTheSpaWhenOpenedOrRefreshed(String route) throws Exception {
    MockMvcBuilders.standaloneSetup(new SpaController()).build().perform(get(route))
        .andExpect(status().isOk()).andExpect(forwardedUrl("/index.html"));
  }

  @ParameterizedTest
  @ValueSource(strings={"/api/v1/courses","/api/v1/evaluation/run/scoring"})
  void apiRequestsAreNotForwardedToHtml(String route) throws Exception {
    MockMvcBuilders.standaloneSetup(new SpaController()).build().perform(get(route))
        .andExpect(status().isNotFound()).andExpect(forwardedUrl(null));
  }

  @Test void actuatorIsNotForwardedToHtml() throws Exception {
    MockMvcBuilders.standaloneSetup(new SpaController()).build().perform(get("/actuator/health"))
        .andExpect(status().isNotFound()).andExpect(forwardedUrl(null));
  }

  @ParameterizedTest
  @ValueSource(strings={"/assets/index-abc123.js","/assets/index-abc123.css","/favicon.ico"})
  void staticAssetsAreNotSwallowed(String route) throws Exception {
    MockMvcBuilders.standaloneSetup(new SpaController()).build().perform(get(route))
        .andExpect(status().isNotFound()).andExpect(forwardedUrl(null));
  }

  @Test void unknownDeepRoutesKeepNotFound() throws Exception {
    MockMvcBuilders.standaloneSetup(new SpaController()).build().perform(get("/unknown/deep/route"))
        .andExpect(status().isNotFound()).andExpect(forwardedUrl(null));
  }
}
