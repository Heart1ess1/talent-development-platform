package com.talent.platform.common;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class SpaController {
  /** 一段路径的前端路由（登录、工作台、我的画像等），以及根级旧地址。 */
  @GetMapping("/{path:[a-zA-Z0-9_-]+}")
  public String spa(){return "forward:/index.html";}

  /**
   * 多段路径的前端路由白名单：只有前端实际存在的五个一级前缀，任意深度刷新/直开都回 index.html。
   * 其余路径（/api、/actuator、/assets 等）不匹配，继续由接口、Actuator 与静态资源处理，未知路径保留 404 语义。
   */
  @GetMapping({"/courses/{first:[a-zA-Z0-9_-]+}/**","/exams/{first:[a-zA-Z0-9_-]+}/**","/evaluation/{first:[a-zA-Z0-9_-]+}/**",
      "/files/{first:[a-zA-Z0-9_-]+}/**","/training-plans/{first:[a-zA-Z0-9_-]+}/**"})
  public String nestedSpa(){return "forward:/index.html";}
}
