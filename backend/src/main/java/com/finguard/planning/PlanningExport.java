package com.finguard.planning;

import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class PlanningExport {
    private final Plans plans;
    private final Recurring recurring;
    PlanningExport(Plans plans, Recurring recurring) { this.plans=plans; this.recurring=recurring; }

    public Snapshot snapshot(UUID owner) {
        return new Snapshot(plans.budgets(owner,null),
            plans.goals(owner).stream().map(goal -> new GoalData(goal,plans.contributions(owner,goal.id()))).toList(),
            recurring.list(owner,null));
    }

    public record Snapshot(List<Plans.Budget> budgets,List<GoalData> goals,List<Recurring.Subscription> subscriptions) {}
    public record GoalData(Plans.Goal goal,List<Plans.Contribution> contributions) {}
}
