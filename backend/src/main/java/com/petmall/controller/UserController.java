package com.petmall.controller;

import com.petmall.common.JwtUtil;
import com.petmall.common.Result;
import com.petmall.config.AlipayProperties;
import com.petmall.entity.RechargeRecord;
import com.petmall.entity.User;
import com.petmall.mapper.RechargeRecordMapper;
import com.petmall.pay.AlipayGateway;
import com.petmall.service.AuthService;
import com.petmall.service.PhoneAuthService;
import com.petmall.service.RechargeService;
import com.petmall.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/user")
public class UserController {
    private static final Logger log = LoggerFactory.getLogger(UserController.class);

    @Autowired
    private UserService userService;
    @Autowired
    private AuthService authService;
    @Autowired
    private PhoneAuthService phoneAuthService;
    @Autowired
    private JwtUtil jwtUtil;
    // 注入RechargeRecordMapper
    @Autowired
    private RechargeRecordMapper rechargeRecordMapper;
    @Autowired
    private RechargeService rechargeService;
    @Autowired
    private AlipayGateway alipayGateway;
    @Autowired
    private AlipayProperties alipayProperties;

    @PostMapping("/login")
    public Result<Map<String, Object>> login(@RequestBody Map<String, String> params,
                                             HttpServletRequest request) {
        String username = params.get("username");
        String password = params.get("password");
        String ip = clientIp(request);

        // ① 爆破锁定检查（Redis，故障自动降级放行）
        if (authService.isLocked(ip, username)) {
            return Result.error(429, "尝试次数过多，请 30 分钟后再试");
        }

        User user = userService.login(username, password);
        if (user == null) {
            // ② 密码错误：记一次失败，达到阈值自动锁定
            authService.recordFailure(ip, username);
            return Result.error("用户名或密码错误");
        }
        if (user.getStatus() == 0) {
            return Result.error("账号已被禁用");
        }

        // ③ 登录成功：清空失败计数，签发带版本号的 token
        authService.clearFailures(ip, username);
        String token = jwtUtil.generateToken(user.getId(), user.getUsername(), user.getRole());
        Map<String, Object> data = new HashMap<>();
        data.put("token", token);
        data.put("user", user);
        return Result.success(data);
    }

    /** 退出登录：版本号 +1，当前 token 及所有旧 token 立即失效。 */
    @PostMapping("/logout")
    public Result<String> logout(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        authService.bumpVersion(userId);
        return Result.success("已退出登录");
    }

    // ── 手机号验证码（docs/account/phone-auth-v1.md）──────────────────

    /** 发送短信验证码（有阿里云凭据发真短信，否则 Log 降级）。 */
    @PostMapping("/sms/send")
    public Result<String> sendSmsCode(@RequestBody Map<String, String> params) {
        String err = phoneAuthService.sendCode(params.get("phone"), params.get("scene"));
        return err == null ? Result.success("验证码已发送") : Result.error(400, err);
    }

    /** 手机号验证码登录（未注册手机号自动注册）。 */
    @PostMapping("/phone/login")
    public Result<Map<String, Object>> phoneLogin(@RequestBody Map<String, String> params) {
        try {
            return Result.success(phoneAuthService.loginWithCode(
                    params.get("phone"), params.get("code")));
        } catch (RuntimeException e) {
            return Result.error(400, e.getMessage());
        }
    }

    /** 手机号注册（已注册则拒绝）。 */
    @PostMapping("/phone/register")
    public Result<Map<String, Object>> phoneRegister(@RequestBody Map<String, String> params) {
        try {
            return Result.success(phoneAuthService.registerWithCode(
                    params.get("phone"), params.get("code"), params.get("password")));
        } catch (RuntimeException e) {
            return Result.error(400, e.getMessage());
        }
    }

    /** 商家手机号验证码登录（只放行 role=1，docs/account/merchant-phone-auth-v1.md）。 */
    @PostMapping("/merchant/phone/login")
    public Result<Map<String, Object>> merchantPhoneLogin(@RequestBody Map<String, String> params) {
        try {
            return Result.success(phoneAuthService.merchantLoginWithCode(
                    params.get("phone"), params.get("code")));
        } catch (RuntimeException e) {
            return Result.error(400, e.getMessage());
        }
    }

    /** 商家手机号注册（一个手机号一个账号，merchant-register 场景验证码）。 */
    @PostMapping("/merchant/phone/register")
    public Result<Map<String, Object>> merchantPhoneRegister(@RequestBody Map<String, String> params) {
        try {
            return Result.success(phoneAuthService.merchantRegisterWithCode(
                    params.get("phone"), params.get("code"), params.get("password")));
        } catch (RuntimeException e) {
            return Result.error(400, e.getMessage());
        }
    }

    /** 手机号重置密码。 */
    @PostMapping("/phone/reset-password")
    public Result<String> phoneResetPassword(@RequestBody Map<String, String> params) {
        String err = phoneAuthService.resetPasswordWithCode(
                params.get("phone"), params.get("code"), params.get("newPassword"));
        return err == null ? Result.success("密码重置成功") : Result.error(400, err);
    }

    /** 取真实 IP：容器经 nginx 反代，优先 X-Forwarded-For 第一段。 */
    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.trim().isEmpty()) {
            return forwarded.split(",")[0].trim();
        }
        String real = request.getHeader("X-Real-IP");
        if (real != null && !real.trim().isEmpty()) return real.trim();
        return request.getRemoteAddr();
    }

    @PostMapping("/register")
    public Result<String> register(@RequestBody User user) {
        if (userService.register(user)) {
            return Result.success("注册成功");
        }
        return Result.error("注册失败，用户名已存在");
    }

    @GetMapping("/info")
    public Result<User> getUserInfo(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        User user = userService.getUserInfo(userId);
        return Result.success(user);
    }

    @PutMapping("/info")
    public Result<String> updateUserInfo(@RequestBody User user, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        user.setId(userId);
        if (userService.updateUserInfo(user)) {
            return Result.success("更新成功");
        }
        return Result.error("更新失败");
    }

    @PutMapping("/password")
    public Result<String> updatePassword(@RequestBody Map<String, String> params, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        String oldPassword = params.get("oldPassword");
        String newPassword = params.get("newPassword");
        if (userService.updatePassword(userId, oldPassword, newPassword)) {
            authService.bumpVersion(userId); // 改密后所有旧 token 失效
            return Result.success("密码修改成功");
        }
        return Result.error("密码修改失败，原密码错误");
    }

    @PostMapping("/reset-password")
    public Result<String> resetPassword(@RequestBody Map<String, String> params) {
        String email = params.get("email");
        String newPassword = params.get("newPassword");
        if (userService.resetPassword(email, newPassword)) {
            return Result.success("密码重置成功");
        }
        return Result.error("密码重置失败，邮箱不存在");
    }

    // 管理员接口
    @GetMapping("/list")
    public Result<Map<String, Object>> getUserList(@RequestParam(required = false) Integer role,
                                                   @RequestParam(required = false) Integer status,
                                                   @RequestParam(defaultValue = "1") Integer page,
                                                   @RequestParam(defaultValue = "10") Integer size,
                                                   HttpServletRequest request) {
        Integer userRole = (Integer) request.getAttribute("role");
        if (userRole != 2) {
            return Result.error(403, "无权限访问");
        }
        int p = page == null || page < 1 ? 1 : page;
        int s = size == null || size < 1 ? 10 : Math.min(size, 50);
        return Result.success(userService.getUserPage(role, status, p, s));
    }

    @PutMapping("/status")
    public Result<String> updateUserStatus(@RequestBody Map<String, Object> params, HttpServletRequest request) {
        Integer userRole = (Integer) request.getAttribute("role");
        if (userRole != 2) {
            return Result.error(403, "无权限访问");
        }
        Long id = Long.valueOf(params.get("id").toString());
        Integer status = Integer.valueOf(params.get("status").toString());
        if (userService.updateUserStatus(id, status)) {
            return Result.success("状态更新成功");
        }
        return Result.error("状态更新失败");
    }

    @PutMapping("/reset-password-admin")
    public Result<String> resetUserPassword(@RequestBody Map<String, String> params, HttpServletRequest request) {
        Integer userRole = (Integer) request.getAttribute("role");
        if (userRole != 2) {
            return Result.error(403, "无权限访问");
        }
        Long id = Long.valueOf(params.get("id"));
        String newPassword = params.get("newPassword");
        if (userService.resetUserPassword(id, newPassword)) {
            return Result.success("密码重置成功");
        }
        return Result.error("密码重置失败");
    }

    @PostMapping("/admin/create-merchant")
    public Result<String> createMerchant(@RequestBody User user, HttpServletRequest request) {
        Integer userRole = (Integer) request.getAttribute("role");
        if (userRole != 2) {
            return Result.error(403, "无权限访问");
        }
        user.setRole(1); // 设置为商家角色
        if (userService.register(user)) {
            return Result.success("商家创建成功");
        }
        return Result.error("商家创建失败，用户名已存在");
    }

    /** 发起支付宝充值：返回 {form, rechargeNo}，前端开收银台并用 rechargeNo 轮询。 */
    @PostMapping("/recharge/alipay")
    public Result<Map<String, Object>> rechargeAlipay(@RequestBody Map<String, Object> params,
                                                       HttpServletRequest request) {
        if (!alipayProperties.isReady()) {
            return Result.error(403, "支付宝未配置：请在 application-local.yml 填写 alipay.* 后重启");
        }
        Long userId = (Long) request.getAttribute("userId");
        try {
            BigDecimal amount = new BigDecimal(params.get("amount").toString());
            String rechargeNo = rechargeService.createAlipayRecharge(userId, amount);
            // 充值付完跳个人中心（订单支付仍是默认的 /order-list）
            String form = alipayGateway.buildPagePayForm(rechargeNo, amount,
                    "宠旅驿站账户充值 " + rechargeNo, alipayProperties.rechargeReturnUrl());
            Map<String, Object> data = new HashMap<>();
            data.put("form", form);
            data.put("rechargeNo", rechargeNo);
            return Result.success(data);
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("发起支付宝充值失败 userId={}", userId, e);
            return Result.error("发起充值失败：" + e.getMessage());
        }
    }

    /** 充值状态查询（前端轮询；必要时主动查单兜底）。 */
    @GetMapping("/recharge/status/{rechargeNo}")
    public Result<Map<String, Object>> rechargeStatus(@PathVariable String rechargeNo,
                                                       HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        return Result.success(rechargeService.queryStatus(userId, rechargeNo));
    }

    /**
     * 我的充值记录：只返回当前登录用户自己的单（涉及金额，用户有权对账）。
     * 管理员视角仍走 /admin/recharge/list。
     */
    @GetMapping("/recharge/list")
    public Result<Map<String, Object>> myRechargeList(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size,
            HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        int p = page == null || page < 1 ? 1 : page;
        int s = size == null || size < 1 ? 10 : Math.min(size, 50);
        List<RechargeRecord> records = rechargeRecordMapper.selectByPage(userId, null, (p - 1) * s, s);
        Map<String, Object> data = new HashMap<>();
        data.put("list", records);
        data.put("total", rechargeRecordMapper.count(userId, null));
        data.put("page", p);
        data.put("size", s);
        return Result.success(data);
    }

    /**
     * 管理员分页查询充值记录（只读，仅role=2可访问）。
     * 充值全自动到账，无人工审核——异常单在 /pay/anomalies 监控。
     */
    @GetMapping("/admin/recharge/list")
    public Result<Map<String, Object>> getRechargeRecordList(
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) Integer status,
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "10") Integer pageSize,
            HttpServletRequest request) {
        // 权限校验
        Integer userRole = (Integer) request.getAttribute("role");
        if (userRole != 2) {
            return Result.error(403, "无权限访问");
        }
        // 分页计算
        Integer offset = (pageNum - 1) * pageSize;
        // 查询数据
        List<RechargeRecord> records = rechargeRecordMapper.selectByPage(userId, status, offset, pageSize);
        Integer total = rechargeRecordMapper.count(userId, status);
        // 构造返回数据
        Map<String, Object> data = new HashMap<>();
        data.put("list", records);
        data.put("total", total);
        data.put("pageNum", pageNum);
        data.put("pageSize", pageSize);
        return Result.success(data);
    }
}

