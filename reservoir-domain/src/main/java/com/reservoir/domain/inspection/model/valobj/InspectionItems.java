package com.reservoir.domain.inspection.model.valobj;

import com.reservoir.types.enums.DictEnums;
import com.reservoir.types.exception.BusinessException;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 巡检检查项的一致性与状态推导规则。纯领域规则，不依赖 Spring、不触仓储。
 *
 * <p>核心约束只有一条，但它是整个 P5 的立身之本：<b>检查项与主状态不能互相矛盾</b>。
 * 若 4 个检查项里有任一"异常"而主状态写"正常"，这条巡检在列表里看着一切正常，
 * 实际问题就漏过去了；反过来主状态写"异常"却没有任何异常检查项，则无法追责到具体部位。
 * 因此这里不只做校验，还直接由检查项<b>推导</b>主状态，从源头杜绝矛盾。</p>
 *
 * <p>推导口径：</p>
 * <ul>
 *   <li>任一检查项"异常" → 主状态"异常"；</li>
 *   <li>否则任一检查项"无法检查" → 主状态"无法检查"（部分没看到，就不能说整体正常）；</li>
 *   <li>全部"正常" → 主状态"正常"。</li>
 * </ul>
 */
public final class InspectionItems {

    /** 开题 1.2 的四类检查对象，顺序即前端表单默认顺序 */
    public static final List<String> ITEM_TYPES = List.of(
            "坝体坝坡", "泄水建筑物", "库岸边坡", "周边排水通道");

    private InspectionItems() {
    }

    /**
     * 由检查项推导主状态。空列表返回 null，表示"未提交检查项"，由调用方决定是否沿用旧状态。
     */
    public static String deriveStatus(List<String> results) {
        if (results == null || results.isEmpty()) {
            return null;
        }
        boolean anyUnchecked = false;
        for (String result : results) {
            if (DictEnums.InspectionStatus.ABNORMAL.getCode().equals(result)) {
                return DictEnums.InspectionStatus.ABNORMAL.getCode();
            }
            if (DictEnums.InspectionStatus.UNCHECKED.getCode().equals(result)) {
                anyUnchecked = true;
            }
        }
        return anyUnchecked
                ? DictEnums.InspectionStatus.UNCHECKED.getCode()
                : DictEnums.InspectionStatus.NORMAL.getCode();
    }

    /**
     * 校验并规范化一组检查项结果：检查对象必须是四类之一且不重复，结果必须是三种之一。
     *
     * @param itemTypes 检查对象类型，与 results 一一对应
     * @param results   检查结果
     * @return 规范化后的结果列表（去空格），可直接用于推导主状态
     * @throws BusinessException 校验不通过，400
     */
    public static List<String> validate(List<String> itemTypes, List<String> results) {
        if (itemTypes == null || results == null || itemTypes.size() != results.size()) {
            throw new BusinessException(400, "检查项与检查结果数量不一致");
        }
        if (itemTypes.size() > ITEM_TYPES.size()) {
            throw new BusinessException(400, "检查项最多 " + ITEM_TYPES.size() + " 项，对应四类检查对象");
        }
        Set<String> seen = new LinkedHashSet<>();
        List<String> normalized = new ArrayList<>(results.size());
        for (int i = 0; i < itemTypes.size(); i++) {
            String type = itemTypes.get(i) == null ? "" : itemTypes.get(i).trim();
            if (!ITEM_TYPES.contains(type)) {
                throw new BusinessException(400, "检查对象只允许：" + String.join("、", ITEM_TYPES)
                        + "，当前为「" + type + "」");
            }
            if (!seen.add(type)) {
                throw new BusinessException(400, "检查对象重复：" + type);
            }
            String result = results.get(i) == null ? "" : results.get(i).trim();
            if (!isValidResult(result)) {
                throw new BusinessException(400, "检查结果只允许：正常、异常、无法检查，当前为「" + result + "」");
            }
            normalized.add(result);
        }
        return normalized;
    }

    /**
     * 校验"主状态与检查项不矛盾"。仅在显式指定了主状态时调用；
     * 若两者推导结果不同直接拒绝，而不是静默覆盖用户的选择——否则用户以为改成功了。
     */
    public static void requireConsistent(String declaredStatus, List<String> results) {
        String derived = deriveStatus(results);
        if (declaredStatus == null || declaredStatus.isBlank() || derived == null) {
            return;
        }
        if (!declaredStatus.trim().equals(derived)) {
            throw new BusinessException(400, "巡检状态与检查项不一致：按检查项应为「" + derived
                    + "」，提交的是「" + declaredStatus.trim() + "」");
        }
    }

    private static boolean isValidResult(String result) {
        return DictEnums.InspectionStatus.NORMAL.getCode().equals(result)
                || DictEnums.InspectionStatus.ABNORMAL.getCode().equals(result)
                || DictEnums.InspectionStatus.UNCHECKED.getCode().equals(result);
    }
}
