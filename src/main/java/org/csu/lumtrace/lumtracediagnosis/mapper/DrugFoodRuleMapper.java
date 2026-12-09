package org.csu.lumtrace.lumtracediagnosis.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.csu.lumtrace.lumtracediagnosis.entity.DrugFoodRule;

import java.util.List;

@Mapper
public interface DrugFoodRuleMapper {

    /**
     * 只取最匹配的一条：
     * 1) 完全同名优先；
     * 2) 支持「头孢」命中「头孢类抗生素」；
     * 3) 支持「头孢类抗生素胶囊」命中「头孢类抗生素」（输入包含库内药名）；
     * 多条命中时取药名最短的，避免「头孢类抗生素」被「头孢类抗生素分散片」抢走。
     */
    @Select("""
        SELECT * FROM t_drug_food_rule
        WHERE drug_name = #{name}
           OR drug_name LIKE CONCAT('%', #{name}, '%')
           OR #{name} LIKE CONCAT('%', drug_name, '%')
        ORDER BY CHAR_LENGTH(drug_name) ASC
        LIMIT 1
    """)
    DrugFoodRule selectBestMatch(@Param("name") String name);

    @Select("SELECT * FROM t_drug_food_rule ORDER BY drug_name")
    List<DrugFoodRule> selectAll();
}
