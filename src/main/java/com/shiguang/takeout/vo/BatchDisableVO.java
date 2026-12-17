package com.shiguang.takeout.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 批量停用的返回结果
 *
 * 只回一个 updatedCount：实际被改成停用的账号数。
 * 注意它不是「传入了多少个 id」—— 已经停用的、不存在的 id 不会被计数，
 * 所以同一批 id 再调一次，updatedCount 就是 0（接口幂等）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BatchDisableVO {

    /** 实际更新的行数 */
    private int updatedCount;
}
