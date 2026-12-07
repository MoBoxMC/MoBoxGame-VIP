package org.moboxmc.MoBoxGame.VIP.Service;

import org.moboxmc.MoBoxGame.VIP.API.VipGrant;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 多等级 VIP 记录筛选规则。
 */
public final class VipGrantSelection {
    private static final Comparator<VipGrant> CURRENT_ORDER = new Comparator<VipGrant>() {
        @Override
        public int compare(VipGrant left, VipGrant right) {
            int levelCompare = Integer.compare(right.getLevel(),left.getLevel());
            if (levelCompare != 0) {
                return levelCompare;
            }
            return Long.compare(right.getExpiresAt(),left.getExpiresAt());
        }
    };

    private VipGrantSelection() {
    }

    public static List<VipGrant> activeSorted(List<VipGrant> grants, long now) {
        if (grants == null || grants.isEmpty()) {
            return Collections.emptyList();
        }
        List<VipGrant> active = new ArrayList<VipGrant>();
        for (VipGrant grant : grants) {
            if (grant != null && grant.isActive(now)) {
                active.add(grant);
            }
        }
        Collections.sort(active,CURRENT_ORDER);
        return Collections.unmodifiableList(active);
    }

    public static VipGrant current(List<VipGrant> grants, long now) {
        List<VipGrant> active = activeSorted(grants,now);
        return active.isEmpty() ? null : active.get(0);
    }
}