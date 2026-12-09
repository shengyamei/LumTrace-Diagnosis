package org.csu.lumtrace.lumtracediagnosis.controller;

import org.csu.lumtrace.lumtracediagnosis.common.exception.BusinessException;
import org.csu.lumtrace.lumtracediagnosis.common.exception.GlobalExceptionHandler;
import org.csu.lumtrace.lumtracediagnosis.common.util.JwtUtil;
import org.csu.lumtrace.lumtracediagnosis.dto.response.DiagnosisResponse;
import org.csu.lumtrace.lumtracediagnosis.dto.response.DrugFoodResponse;
import org.csu.lumtrace.lumtracediagnosis.entity.DiagnosisRecord;
import org.csu.lumtrace.lumtracediagnosis.entity.DiagnosisReport;
import org.csu.lumtrace.lumtracediagnosis.interceptor.AuthInterceptor;
import org.csu.lumtrace.lumtracediagnosis.service.DiagnosisService;
import org.csu.lumtrace.lumtracediagnosis.service.DrugFoodService;
import org.csu.lumtrace.lumtracediagnosis.service.ReportService;
import org.csu.lumtrace.lumtracediagnosis.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 接口契约测试（成员C / W2 测试交付物）。
 * <p>
 * 只启动 Controller + 全局异常处理器 + JWT 拦截器，Service 全部 mock，
 * <b>不连数据库、不调大模型</b>，断网或无 MySQL 的机器上也能跑。
 * <p>
 * 断言口径统一为「HTTP 状态 + 响应体 code」，接口文档冻结后可据此逐条核对：
 * 业务错误返回 HTTP 200 + body.code，鉴权失败返回 HTTP 401。
 */
class ApiContractTest {

    private static final String SECRET = "lumtrace-contract-test-secret-key-0123456789";
    private static final String AUTH = "Authorization";

    private MockMvc mockMvc;
    private JwtUtil jwtUtil;
    private DrugFoodService drugFoodService;
    private DiagnosisService diagnosisService;
    private UserService userService;
    private ReportService reportService;

    @BeforeEach
    void setUp() {
        drugFoodService = mock(DrugFoodService.class);
        diagnosisService = mock(DiagnosisService.class);
        userService = mock(UserService.class);
        reportService = mock(ReportService.class);

        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", SECRET);
        ReflectionTestUtils.setField(jwtUtil, "expireMinutes", 60L);
        jwtUtil.init();

        AuthInterceptor interceptor = new AuthInterceptor();
        ReflectionTestUtils.setField(interceptor, "jwtUtil", jwtUtil);
        ReflectionTestUtils.setField(interceptor, "header", AUTH);
        ReflectionTestUtils.setField(interceptor, "prefix", "Bearer ");

        mockMvc = MockMvcBuilders.standaloneSetup(
                        withField(new DrugFoodController(), "drugFoodService", drugFoodService),
                        withField(new DiagnosisController(), "diagnosisService", diagnosisService),
                        withField(new UserController(), "userService", userService),
                        withField(new ReportController(), "reportService", reportService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validator())
                // 与 WebMvcConfig 保持一致：登录/注册/症状列表免登录，其余接口需 Token
                .addMappedInterceptors(
                        new String[]{"/drug-food/**", "/diagnosis/**", "/report/**", "/user/me"},
                        interceptor)
                .build();
    }

    @Test
    @DisplayName("未带 Token 访问受保护接口返回 HTTP 401")
    void shouldRejectWithoutToken() throws Exception {
        MvcResult result = mockMvc.perform(get("/drug-food/query").param("name", "头孢")).andReturn();

        assertEquals(401, result.getResponse().getStatus());
        assertTrue(body(result).contains("\"code\":401"));
    }

    @Test
    @DisplayName("登录接口免 Token，正常返回 token")
    void shouldAllowLoginWithoutToken() throws Exception {
        when(userService.login(any())).thenReturn(Map.of("token", "mock-token", "role", "PATIENT"));

        MvcResult result = mockMvc.perform(post("/user/login")
                        .contentType("application/json")
                        .content("{\"username\":\"patient01\",\"password\":\"123456\"}"))
                .andReturn();

        assertEquals(200, result.getResponse().getStatus());
        assertTrue(body(result).contains("\"code\":200"));
        assertTrue(body(result).contains("mock-token"));
    }

    @Test
    @DisplayName("登录参数为空返回 code=400 参数校验失败")
    void shouldValidateLoginBody() throws Exception {
        MvcResult result = mockMvc.perform(post("/user/login")
                        .contentType("application/json")
                        .content("{\"username\":\"\",\"password\":\"\"}"))
                .andReturn();

        assertTrue(body(result).contains("\"code\":400"));
        assertTrue(body(result).contains("参数校验失败"));
    }

    @Test
    @DisplayName("带 Token 查询禁忌，命中知识库返回 source=KB")
    void shouldQueryDrugFoodWithToken() throws Exception {
        DrugFoodResponse resp = new DrugFoodResponse();
        resp.setQueryName("头孢");
        resp.setDrugName("头孢克肟");
        resp.setSource("KB");
        resp.setMatched(true);
        when(drugFoodService.query("头孢")).thenReturn(resp);

        MvcResult result = mockMvc.perform(get("/drug-food/query")
                        .param("name", "头孢")
                        .header(AUTH, token()))
                .andReturn();

        assertEquals(200, result.getResponse().getStatus());
        assertTrue(body(result).contains("\"code\":200"));
        assertTrue(body(result).contains("头孢克肟"));
    }

    @Test
    @DisplayName("禁忌查询缺少 name 参数返回 code=400，而不是 500")
    void shouldReturn400WhenParamMissing() throws Exception {
        MvcResult result = mockMvc.perform(get("/drug-food/query").header(AUTH, token())).andReturn();

        assertTrue(body(result).contains("\"code\":400"));
        assertTrue(body(result).contains("缺少必填参数"));
    }

    @Test
    @DisplayName("症状与主诉都为空时返回 code=400（服务层校验）")
    void shouldRejectEmptyDiagnosisInput() throws Exception {
        when(diagnosisService.diagnose(anyLong(), any()))
                .thenThrow(new BusinessException(400, "请输入症状描述或至少选择一个症状"));

        MvcResult result = mockMvc.perform(post("/diagnosis/submit")
                        .header(AUTH, token())
                        .contentType("application/json")
                        .content("{\"symptomIds\":[],\"age\":30,\"gender\":1}"))
                .andReturn();

        assertTrue(body(result).contains("\"code\":400"));
        assertTrue(body(result).contains("请输入症状描述"));
    }

    @Test
    @DisplayName("只传主诉文本、不传症状ID即可提交分诊（D9）")
    void shouldSubmitDiagnosisWithTextOnly() throws Exception {
        DiagnosisResponse resp = new DiagnosisResponse();
        resp.setRecordId(100L);
        resp.setDeptName("耳鼻喉科");
        resp.setRegisterUrl("/api/mock-register.html?dept=%E8%80%B3%E9%BC%BB%E5%96%89%E7%A7%91");
        when(diagnosisService.diagnose(anyLong(), any())).thenReturn(resp);

        MvcResult result = mockMvc.perform(post("/diagnosis/submit")
                        .header(AUTH, token())
                        .contentType("application/json")
                        .content("{\"selfDescription\":\"反复喉咙疼、发烧3天\"}"))
                .andReturn();

        String body = body(result);
        assertEquals(200, result.getResponse().getStatus());
        assertTrue(body.contains("耳鼻喉科"));
        assertTrue(body.contains("mock-register.html"));
    }

    @Test
    @DisplayName("非法 JSON 请求体返回 code=400，而不是 500")
    void shouldRejectMalformedJsonBody() throws Exception {
        MvcResult result = mockMvc.perform(post("/diagnosis/submit")
                        .header(AUTH, token())
                        .contentType("application/json")
                        .content("{\"selfDescription\":"))
                .andReturn();

        assertTrue(body(result).contains("\"code\":400"));
        assertTrue(body(result).contains("请求体解析失败"));
    }

    @Test
    @DisplayName("超长主诉（8000字）不导致 500")
    void shouldTolerateVeryLongDescription() throws Exception {
        String longText = "反复咳嗽".repeat(2000);
        DiagnosisResponse resp = new DiagnosisResponse();
        resp.setRecordId(101L);
        when(diagnosisService.diagnose(anyLong(), any())).thenReturn(resp);

        MvcResult result = mockMvc.perform(post("/diagnosis/submit")
                        .header(AUTH, token())
                        .contentType("application/json")
                        .content("{\"selfDescription\":\"" + longText + "\"}"))
                .andReturn();

        assertEquals(200, result.getResponse().getStatus());
    }

    @Test
    @DisplayName("提交诊断成功返回 recordId")
    void shouldSubmitDiagnosis() throws Exception {
        DiagnosisResponse resp = new DiagnosisResponse();
        resp.setRecordId(99L);
        resp.setDeptName("耳鼻喉科");
        when(diagnosisService.diagnose(anyLong(), any())).thenReturn(resp);

        MvcResult result = mockMvc.perform(post("/diagnosis/submit")
                        .header(AUTH, token())
                        .contentType("application/json")
                        .content("{\"symptomIds\":[1,2],\"age\":30,\"gender\":1}"))
                .andReturn();

        assertEquals(200, result.getResponse().getStatus());
        assertTrue(body(result).contains("\"recordId\":99"));
        assertTrue(body(result).contains("耳鼻喉科"));
    }

    @Test
    @DisplayName("报告编号不存在返回 code=404")
    void shouldReturn404WhenReportMissing() throws Exception {
        when(reportService.getByNo("RPT-NOT-EXIST")).thenThrow(new BusinessException(404, "报告不存在"));

        MvcResult result = mockMvc.perform(get("/report/no/RPT-NOT-EXIST").header(AUTH, token())).andReturn();

        assertTrue(body(result).contains("\"code\":404"));
        assertTrue(body(result).contains("报告不存在"));
    }

    @Test
    @DisplayName("路径参数类型错误返回 code=400")
    void shouldReturn400WhenPathIdNotNumber() throws Exception {
        MvcResult result = mockMvc.perform(get("/diagnosis/abc").header(AUTH, token())).andReturn();

        assertTrue(body(result).contains("\"code\":400"));
        assertTrue(body(result).contains("参数类型错误"));
    }

    @Test
    @DisplayName("患者查看他人诊断记录返回 code=403")
    void shouldRejectReadingOthersRecord() throws Exception {
        DiagnosisRecord record = new DiagnosisRecord();
        record.setId(5L);
        record.setUserId(2L);
        when(diagnosisService.getById(5L)).thenReturn(record);

        MvcResult result = mockMvc.perform(get("/diagnosis/5").header(AUTH, token())).andReturn();

        assertTrue(body(result).contains("\"code\":403"));
        assertTrue(body(result).contains("无权查看他人的诊断记录"));
    }

    @Test
    @DisplayName("患者查看自己的诊断记录正常返回")
    void shouldAllowReadingOwnRecord() throws Exception {
        DiagnosisRecord record = new DiagnosisRecord();
        record.setId(6L);
        record.setUserId(1L);
        when(diagnosisService.getById(6L)).thenReturn(record);

        MvcResult result = mockMvc.perform(get("/diagnosis/6").header(AUTH, token())).andReturn();

        assertEquals(200, result.getResponse().getStatus());
        assertTrue(body(result).contains("\"code\":200"));
    }

    @Test
    @DisplayName("患者调用医生复核接口返回 code=403，且不触达 Service")
    void shouldRejectPatientReview() throws Exception {
        MvcResult result = mockMvc.perform(post("/report/review/1")
                        .header(AUTH, token())
                        .contentType("application/json")
                        .content("{\"review\":\"同意\"}"))
                .andReturn();

        assertTrue(body(result).contains("\"code\":403"));
        assertTrue(body(result).contains("仅医生可复核报告"));
        verifyNoInteractions(reportService);
    }

    @Test
    @DisplayName("医生复核通过，返回已复核状态")
    void shouldAllowDoctorReview() throws Exception {
        DiagnosisReport report = new DiagnosisReport();
        report.setId(1L);
        report.setStatus("DOCTOR_REVIEWED");
        when(reportService.review(eq(9L), eq(1L), eq("同意AI建议"))).thenReturn(report);

        MvcResult result = mockMvc.perform(post("/report/review/1")
                        .header(AUTH, token(9L, "DOCTOR"))
                        .contentType("application/json")
                        .content("{\"review\":\"同意AI建议\"}"))
                .andReturn();

        assertEquals(200, result.getResponse().getStatus());
        assertTrue(body(result).contains("DOCTOR_REVIEWED"));
    }

    @Test
    @DisplayName("复核意见为空返回 code=400")
    void shouldValidateReviewText() throws Exception {
        MvcResult result = mockMvc.perform(post("/report/review/1")
                        .header(AUTH, token(9L, "DOCTOR"))
                        .contentType("application/json")
                        .content("{\"review\":\"   \"}"))
                .andReturn();

        assertTrue(body(result).contains("\"code\":400"));
        assertTrue(body(result).contains("复核意见不能为空"));
    }

    private String token() {
        return token(1L, "PATIENT");
    }

    private String token(Long userId, String role) {
        return "Bearer " + jwtUtil.generateToken(userId, "user" + userId, role);
    }

    private String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /** 替代 Spring 容器：直接给 Controller 的 @Autowired 字段塞 mock */
    private static <T> T withField(T bean, String field, Object value) {
        ReflectionTestUtils.setField(bean, field, value);
        return bean;
    }

    private static LocalValidatorFactoryBean validator() {
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        // 不依赖 jakarta.el，避免测试环境缺 EL 实现时校验直接抛异常
        validator.setMessageInterpolator(new ParameterMessageInterpolator());
        validator.afterPropertiesSet();
        return validator;
    }
}
