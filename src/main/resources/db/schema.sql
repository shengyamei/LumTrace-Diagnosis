-- LumTrace-Diagnosis 数据库初始化脚本
-- MySQL 8.x
CREATE DATABASE IF NOT EXISTS lumtrace_diagnosis DEFAULT CHARSET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE lumtrace_diagnosis;

-- 用户
DROP TABLE IF EXISTS t_user;
CREATE TABLE t_user (
    id           BIGINT PRIMARY KEY AUTO_INCREMENT,
    username     VARCHAR(64)  NOT NULL UNIQUE,
    password     VARCHAR(128) NOT NULL COMMENT 'BCrypt或SHA-256摘要',
    nickname     VARCHAR(64),
    phone        VARCHAR(20),
    email        VARCHAR(64),
    gender       TINYINT DEFAULT 0 COMMENT '0未知 1男 2女',
    birth_date   DATE,
    role         VARCHAR(16) DEFAULT 'PATIENT' COMMENT 'PATIENT/DOCTOR/ADMIN',
    status       TINYINT DEFAULT 1 COMMENT '0禁用 1启用',
    create_time  DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time  DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户表';

-- 医生
DROP TABLE IF EXISTS t_doctor;
CREATE TABLE t_doctor (
    id           BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id      BIGINT,
    name         VARCHAR(64) NOT NULL,
    department   VARCHAR(64),
    title        VARCHAR(32),
    hospital     VARCHAR(128),
    specialty    VARCHAR(255),
    introduction TEXT,
    status       TINYINT DEFAULT 1,
    create_time  DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time  DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_dept (department)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='医生表';

-- 症状字典
DROP TABLE IF EXISTS t_symptom;
CREATE TABLE t_symptom (
    id                BIGINT PRIMARY KEY AUTO_INCREMENT,
    name              VARCHAR(64) NOT NULL UNIQUE,
    category          VARCHAR(64),
    description       VARCHAR(255),
    default_severity  TINYINT DEFAULT 1,
    status            TINYINT DEFAULT 1,
    create_time       DATETIME DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='症状字典';

-- 科室分诊规则库（架构说明书 2.5 dept_rule：规则库优先命中，不经大模型）
DROP TABLE IF EXISTS t_dept_rule;
CREATE TABLE t_dept_rule (
    id         BIGINT PRIMARY KEY AUTO_INCREMENT,
    keyword    VARCHAR(64) NOT NULL COMMENT '症状关键词，多个用顿号分隔',
    dept_name  VARCHAR(64) NOT NULL COMMENT '推荐科室，多科室用斜杠分隔',
    tip        VARCHAR(255) COMMENT '就医提示',
    red_flag   TINYINT DEFAULT 0 COMMENT '红旗警示 0否 1是（成员D交付表）',
    KEY idx_keyword (keyword),
    KEY idx_dept (dept_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='科室分诊规则库';

-- 医学知识库：疾病-症状权重
DROP TABLE IF EXISTS t_medical_knowledge;
CREATE TABLE t_medical_knowledge (
    id            BIGINT PRIMARY KEY AUTO_INCREMENT,
    disease_id    BIGINT,
    disease_name  VARCHAR(64) NOT NULL,
    symptom_id    BIGINT NOT NULL,
    weight        DECIMAL(4,3) DEFAULT 0.500,
    required      TINYINT DEFAULT 0,
    KEY idx_disease (disease_name),
    KEY idx_symptom (symptom_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='医学知识库';

-- 药品-饮食禁忌库（架构说明书 2.5 drug_food_rule：命中即返回，未命中转大模型）
DROP TABLE IF EXISTS t_drug_food_rule;
CREATE TABLE t_drug_food_rule (
    id           BIGINT PRIMARY KEY AUTO_INCREMENT,
    drug_name    VARCHAR(64)  NOT NULL COMMENT '药品名',
    contraindication VARCHAR(255) COMMENT '禁忌人群/疾病（成员D交付表）',
    forbid_food  VARCHAR(255) NOT NULL COMMENT '禁忌食物，多个用顿号分隔',
    suggest_food VARCHAR(255) COMMENT '推荐饮食',
    tip          VARCHAR(255) COMMENT '原因与就医提示',
    create_time  DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time  DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_drug (drug_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='药品-饮食禁忌库';

-- 诊断记录
DROP TABLE IF EXISTS t_diagnosis_record;
CREATE TABLE t_diagnosis_record (
    id                  BIGINT PRIMARY KEY AUTO_INCREMENT,
    user_id             BIGINT NOT NULL,
    symptom_ids         VARCHAR(512),
    self_description    TEXT,
    age                 INT,
    gender              TINYINT,
    ai_disease          VARCHAR(64),
    confidence          DECIMAL(4,3),
    ai_suggestion       TEXT,
    candidate_diseases  TEXT COMMENT 'JSON数组',
    status              VARCHAR(16) DEFAULT 'PENDING',
    create_time         DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time         DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI诊断记录';

-- 诊断报告
DROP TABLE IF EXISTS t_diagnosis_report;
CREATE TABLE t_diagnosis_report (
    id             BIGINT PRIMARY KEY AUTO_INCREMENT,
    record_id      BIGINT NOT NULL,
    user_id        BIGINT NOT NULL,
    report_no      VARCHAR(64) UNIQUE,
    content        TEXT,
    doctor_id      BIGINT,
    doctor_review  TEXT,
    status         VARCHAR(32) DEFAULT 'AI_ONLY',
    create_time    DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time    DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_user (user_id),
    KEY idx_doctor (doctor_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='诊断报告';

-- ===================  初始化数据  ===================
-- 常见症状
INSERT INTO t_symptom(name, category, description, default_severity) VALUES
('发热',     '全身',    '体温超过37.3℃',           2),
('咳嗽',     '呼吸系统','刺激性或咳痰',             1),
('咽痛',     '呼吸系统','咽喉疼痛或肿胀',           1),
('流涕',     '呼吸系统','鼻塞或清水样鼻涕',         1),
('头痛',     '神经系统','头部钝痛或搏动性痛',       1),
('肌肉酸痛', '肌肉骨骼','全身酸痛乏力',             1),
('腹泻',     '消化系统','大便次数增多或稀便',       2),
('呕吐',     '消化系统','胃内容物反流',             2),
('腹痛',     '消化系统','腹部隐痛或绞痛',           2),
('胸闷',     '心血管',  '胸部压迫感',               3),
('气促',     '呼吸系统','呼吸费力或加快',           3),
('皮疹',     '皮肤',    '皮肤红斑或瘙痒',           1),
('失眠',     '神经系统','入睡困难或多梦',           1),
('乏力',     '全身',    '精神不振易疲劳',           1);

-- 常见疾病 + 权重（示例：普通感冒、流感、急性胃肠炎、心绞痛）
-- 假设 symptom_id 按插入顺序：1发热 2咳嗽 3咽痛 4流涕 5头痛 6肌肉酸痛 7腹泻 8呕吐 9腹痛 10胸闷 11气促 12皮疹 13失眠 14乏力
INSERT INTO t_medical_knowledge(disease_name, symptom_id, weight, required) VALUES
-- 普通感冒
('普通感冒', 2, 0.9, 1), ('普通感冒', 3, 0.85, 0), ('普通感冒', 4, 0.9, 1), ('普通感冒', 1, 0.4, 0),
-- 流行性感冒
('流行性感冒', 1, 0.95, 1), ('流行性感冒', 6, 0.85, 0), ('流行性感冒', 5, 0.8, 0), ('流行性感冒', 2, 0.7, 0), ('流行性感冒', 14, 0.8, 0),
-- 急性胃肠炎
('急性胃肠炎', 7, 0.9, 1), ('急性胃肠炎', 8, 0.8, 0), ('急性胃肠炎', 9, 0.85, 1), ('急性胃肠炎', 1, 0.5, 0),
-- 心绞痛
('心绞痛', 10, 0.95, 1), ('心绞痛', 11, 0.75, 0), ('心绞痛', 5, 0.4, 0);

-- 科室分诊规则库：成员D《医学合规交付表》正式数据 60 条（W1 40 + W2 20）
-- 关键词多个用顿号分隔，引擎启动时按顿号拆分逐词匹配；red_flag=1 表示急症红旗
INSERT INTO t_dept_rule(keyword, dept_name, tip, red_flag) VALUES
('持续胸痛、压榨感、胸痛伴大汗', '急诊科/心内科', '持续胸痛伴大汗请立刻前往急诊，警惕心梗', 1),
('心慌、心跳快、胸闷', '心内科', '建议心内科评估心律情况', 0),
('呼吸困难、喘不上气', '急诊科/呼吸内科', '明显呼吸困难请优先急诊评估', 1),
('咳嗽咳痰、咽痛、流鼻涕', '呼吸内科', '建议呼吸内科评估呼吸道情况', 0),
('反复发热、高热不退', '发热门诊/感染科', '持续高热请及时线下就医', 1),
('咯血、痰中带血', '呼吸内科', '痰中带血需尽快就诊排查', 1),
('反酸、烧心、上腹痛', '消化内科', '建议消化内科评估胃食管情况', 0),
('呕吐、腹泻、腹痛', '消化内科', '剧烈腹痛、频繁吐泻请急诊', 1),
('便血、黑便', '消化内科', '黑便便血提示消化道出血，尽快就医', 1),
('腹胀、食欲差', '消化内科', '建议消化内科就诊评估', 0),
('腰背痛、活动受限', '骨科', '骨科评估骨骼肌肉情况', 0),
('关节肿痛、局部红热', '骨科/风湿免疫科', '骨科或风湿免疫科评估', 0),
('外伤出血、疑似骨折', '急诊科', '外伤出血请优先急诊处理', 1),
('头晕头昏', '神经内科', '伴肢体无力、口角歪斜请立刻急诊', 1),
('单侧肢体无力、口角歪、说话含糊', '急诊科/神经内科', '高度警惕卒中，立即急诊', 1),
('突发炸裂样头痛', '急诊科/神经内科', '警惕颅内病变，急诊就诊', 1),
('失眠、焦虑、情绪低落', '临床心理科', '心理科评估情绪与睡眠', 0),
('尿频尿急尿痛', '泌尿外科', '泌尿外科排查泌尿系感染', 0),
('血尿', '泌尿外科', '血尿需尽快线下检查', 1),
('排尿困难、尿不出', '急诊科/泌尿外科', '无法排尿请急诊处理', 1),
('皮疹、皮肤瘙痒', '皮肤科', '皮肤科评估皮损情况', 0),
('皮肤破溃、大面积红肿化脓', '皮肤科/急诊', '存在感染风险，请线下处理', 1),
('视力突然下降、视物重影', '眼科', '突发视力下降请尽快眼科急诊', 1),
('眼痛、眼红、异物感', '眼科', '建议眼科就诊', 0),
('耳鸣、听力下降', '耳鼻喉科', '耳鼻喉科评估听力情况', 0),
('鼻出血止不住', '耳鼻喉科/急诊', '持续鼻出血请急诊止血', 1),
('咽痛伴吞咽困难', '耳鼻喉科', '吞咽受阻请尽快就诊', 1),
('月经紊乱、痛经明显', '妇科', '妇科评估月经情况', 0),
('非经期阴道异常出血', '妇科/急诊', '大量异常出血请及时急诊', 1),
('孕期腹痛、阴道流血', '产科急诊', '请立刻前往产科急诊', 1),
('乳房肿块、乳房疼痛', '乳腺外科', '乳腺外科检查评估', 0),
('多饮多尿、体重下降', '内分泌科', '内分泌科排查血糖等指标', 0),
('手抖、怕热多汗', '内分泌科', '建议甲状腺功能评估', 0),
('水肿、下肢浮肿', '肾内科/心内科', '肾内科或心内科评估', 0),
('抽搐、意识丧失', '急诊科', '立刻急诊，警惕癫痫等急症', 1),
('误服药物、毒物', '急诊科', '误服毒物请立刻急诊', 1),
('烫伤、烧伤', '烧伤科/急诊', '大面积烧伤请急诊处理', 1),
('蚊虫叮咬后严重肿胀', '皮肤科/急诊', '伴胸闷、全身瘙痒请急诊抗过敏', 1),
('颈部包块、淋巴结肿大', '普外科', '普外科评估包块性质', 0),
('乏力、不明原因长期消瘦', '全科/体检中心', '全科完善筛查', 0),
('打鼾伴白天犯困', '耳鼻喉科/睡眠门诊', '建议睡眠评估，排查睡眠呼吸暂停', 0),
('牙龈肿痛、牙痛', '口腔科', '建议口腔科就诊', 0),
('口臭反复', '口腔科/消化内科', '口腔或消化道评估', 0),
('颈部僵硬伴发热', '急诊科/神经内科', '警惕颅内感染，请尽快就医', 1),
('全身多处不明淤青', '血液内科', '需排查凝血功能异常', 1),
('食欲亢进伴体重下降', '内分泌科', '建议排查代谢与甲状腺问题', 0),
('怕冷、浮肿、乏力', '内分泌科', '建议甲状腺功能筛查', 0),
('脱发明显', '皮肤科/内分泌科', '评估脱发原因', 0),
('反复口腔溃疡', '口腔科/风湿免疫科', '评估复发性溃疡病因', 0),
('异物卡喉', '急诊科', '不要自行吞咽饭团，请急诊处理', 1),
('儿童持续发热', '儿科', '婴幼儿高热请及时线下就诊', 1),
('儿童呕吐腹泻', '儿科', '警惕脱水，请尽快就诊', 1),
('老年人意识变差', '急诊科', '请优先急诊评估', 1),
('单侧下肢明显肿胀', '血管外科/急诊', '警惕下肢静脉血栓', 1),
('包皮红肿伴尿痛', '泌尿外科/儿科', '建议就诊评估', 0),
('绝经后阴道出血', '妇科', '需尽快排查病因', 1),
('反酸伴吞咽梗阻感', '消化内科', '吞咽梗阻请尽快检查', 1),
('长期反复盗汗', '感染科/全科', '建议完善筛查', 0),
('服药后皮疹', '皮肤科/急诊', '伴胸闷喉头发紧请立即急诊', 1),
('体检指标异常咨询', '全科/对应专科', '请携体检报告线下复诊', 0);

-- 药品-饮食禁忌库：成员D《医学合规交付表》正式数据 60 种（与 db/seed/drug_food_rule_draft.sql、H2 种子一致）
INSERT INTO t_drug_food_rule(drug_name, contraindication, forbid_food, tip) VALUES
('阿司匹林', '活动性消化道出血、严重哮喘、过敏', '酒', '饮酒显著升高消化道出血风险'),
('布洛芬', '严重胃溃疡、严重肾损伤、过敏', '酒', '伤胃、加重肾脏负担'),
('对乙酰氨基酚', '严重肝功能损伤、过敏', '酒', '极易诱发肝损伤'),
('头孢类抗生素', '头孢过敏', '任何含酒精食物饮品', '双硫仑反应，可危及生命'),
('阿莫西林', '青霉素过敏', '无特殊禁忌', '过敏风险，遵医嘱皮试'),
('奥美拉唑', '药物过敏', '辛辣刺激、大量浓茶', '长期使用需遵医嘱'),
('蒙脱石散', '过敏', '大量高脂食物', '影响吸收，与其他药间隔服用'),
('氯雷他定', '过敏', '大量饮酒', '加重嗜睡'),
('西替利嗪', '过敏', '酒', '嗜睡风险增加'),
('二甲双胍', '严重肾衰、酮症酸中毒、过敏', '大量高糖饮料', '警惕乳酸酸中毒'),
('阿卡波糖', '严重胃肠疾病、过敏', '大量蔗糖', '易腹胀腹泻'),
('硝苯地平', '过敏、严重低血压', '西柚及西柚汁', '升高血药浓度，低血压风险'),
('辛伐他汀', '肝病、过敏', '西柚及西柚汁', '增加肌肉损伤风险'),
('华法林', '出血倾向、过敏', '大量菠菜、西兰花', '保持饮食稳定，避免骤增维生素K'),
('甲钴胺', '过敏', '无特殊禁忌', '遵医嘱服用'),
('维生素C', '肾结石易感人群、过敏', '无严格禁忌', '长期超大剂量易结石'),
('复方甘草片', '高血压、心衰、低钾、过敏', '高盐饮食', '升高血压、引起水肿'),
('氨溴索', '过敏', '烈酒', '加重胃肠不适'),
('硝酸甘油', '严重低血压、过敏', '西柚、酒', '血压骤降风险'),
('多潘立酮', '严重心脏基础病、过敏', '大量饮酒', '心律失常风险'),
('左氧氟沙星', '18岁以下、肌腱病史、过敏', '强光暴晒', '易致光敏性皮炎'),
('铝碳酸镁', '过敏', '浓茶、咖啡', '降低药效'),
('格列美脲', '低血糖倾向、过敏', '空腹大量甜食、酗酒', '严重低血糖风险'),
('普萘洛尔', '哮喘、严重房室传导阻滞、过敏', '酒', '低血压、心动过缓加重'),
('乳果糖', '肠梗阻、过敏', '暴饮暴食', '腹泻明显需调整剂量'),
('地高辛', '过敏、严重心律失常', '大量高纤维食物', '影响吸收，需监测血药浓度'),
('依那普利', '血管性水肿病史、过敏', '高盐饮食', '降低降压效果'),
('特拉唑嗪', '过敏、严重低血压', '酒', '体位性低血压风险'),
('硫酸亚铁', '铁过载、过敏', '浓茶、咖啡', '阻碍铁吸收'),
('阿奇霉素', 'QT延长病史、过敏', '大量饮酒', '胃肠道不适加重'),
('氯吡格雷', '活动性出血、过敏', '酒', '出血风险上升'),
('双歧杆菌活菌制剂', '过敏', '高温食物、烈酒', '活菌失活'),
('布地奈德吸入剂', '活动性结核、过敏', '大量辛辣刺激', '口腔念珠菌风险，吸后漱口'),
('塞来昔布', '严重心血管疾病、过敏', '酒', '心血管与消化道风险'),
('氢氯噻嗪', '痛风、严重肾损伤、过敏', '大量高嘌呤饮食', '可诱发痛风'),
('螺内酯', '高钾血症、严重肾衰、过敏', '大量高钾食物', '血钾升高风险'),
('特比萘芬', '活动性肝病、过敏', '酒', '肝损伤风险上升'),
('丙戊酸钠', '肝病、过敏', '酒', '加重中枢抑制'),
('孟鲁司特', '过敏', '无特殊禁忌', '遵医嘱使用'),
('胰酶肠溶胶囊', '过敏', '高温食物', '酶活性下降'),
('格拉司琼', '过敏', '酒', '加重头晕嗜睡'),
('碳酸钙', '高钙血症、肾结石', '大量浓茶', '降低吸收、结石风险'),
('美托洛尔', '哮喘、严重传导阻滞、过敏', '酒', '心动过缓、低血压风险'),
('泼尼松', '活动性感染、严重精神病史、过敏', '大量高糖高盐饮食', '血糖升高、水肿'),
('甲硝唑', '过敏', '酒精', '双硫仑反应'),
('氟康唑', '严重肝病、过敏', '西柚汁', '升高血药浓度'),
('复方氨林巴比妥', '过敏、严重肝肾损伤', '酒', '肝肾毒性叠加'),
('右美沙芬', '痰多排痰困难、过敏', '酒', '抑制呼吸风险'),
('沙丁胺醇', '严重心律失常、过敏', '大量咖啡因', '心慌加重'),
('聚乙二醇', '肠梗阻、过敏', '暴饮暴食', '腹泻脱水风险'),
('依折麦布', '活动性肝病、过敏', '大量酒精', '肝损伤风险'),
('替米沙坦', '妊娠、严重肾动脉狭窄、过敏', '高盐饮食', '降压效果下降'),
('秋水仙碱', '严重肝肾损伤、过敏', '酒', '毒性升高'),
('色甘酸钠', '过敏', '无特殊禁忌', '适合预防性使用'),
('阿仑膦酸钠', '食管疾病、无法直立、过敏', '咖啡、浓茶', '影响吸收，注意服药姿势'),
('卡马西平', '过敏、房室传导阻滞', '酒', '中枢抑制加重'),
('奥司他韦', '过敏', '大量酒精', '胃肠不适加重'),
('肝素', '活动性出血、过敏', '酒', '出血风险升高'),
('苯海拉明', '青光眼、前列腺肥大、过敏', '酒', '明显嗜睡'),
('褪黑素', '过敏、自身免疫病慎用', '酒', '嗜睡加重');

-- 默认管理员/示例用户（密码 123456 的 SHA-256 摘要，W2 用户模块迁移 BCrypt）
INSERT INTO t_user(username, password, nickname, role) VALUES
('admin',    '8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92', '系统管理员', 'ADMIN'),
('patient01','8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92', '演示患者',   'PATIENT');

INSERT INTO t_doctor(user_id, name, department, title, hospital, specialty) VALUES
(NULL, '张伟', '呼吸内科', '主治医师', '中南大学湘雅医院', '慢性咳嗽、哮喘'),
(NULL, '李静', '消化内科', '副主任医师', '湖南省人民医院', '胃肠炎、幽门螺杆菌'),
(NULL, '王强', '心血管内科', '主任医师', '中南大学湘雅二医院', '冠心病、心绞痛');
