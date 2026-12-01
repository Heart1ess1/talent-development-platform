package com.talent.platform.common;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class SpaController {
  @GetMapping("/{path:[a-zA-Z0-9_-]+}")
  public String spa(){return "forward:/index.html";}
  @GetMapping("/courses/{path:[a-zA-Z0-9_-]+}")
  public String courseSpa(){return "forward:/index.html";}
  @GetMapping("/exams/{path:[a-zA-Z0-9_-]+}")
  public String examSpa(){return "forward:/index.html";}
  @GetMapping("/evaluation/{path:[a-zA-Z0-9_-]+}")
  public String evaluationSpa(){return "forward:/index.html";}
  @GetMapping({"/exams/results/{path:[a-zA-Z0-9_-]+}", "/evaluation/results/{path:[a-zA-Z0-9_-]+}"})
  public String nestedResultsSpa(){return "forward:/index.html";}
  @GetMapping("/files/{path:[a-zA-Z0-9_-]+}")
  public String filesSpa(){return "forward:/index.html";}
  @GetMapping("/files/download/{token:[a-zA-Z0-9_-]+}")
  public String fileDownloadSpa(){return "forward:/index.html";}
}
