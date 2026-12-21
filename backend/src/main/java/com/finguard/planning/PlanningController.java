package com.finguard.planning;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.finguard.common.ApiFailure;
import com.finguard.common.ApiProblems;
import com.finguard.security.SessionPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping("/api/v1")
class PlanningController {
    private final Plans plans;
    private final Recurring recurring;
    PlanningController(Plans plans,Recurring recurring) { this.plans=plans; this.recurring=recurring; }

    @GetMapping("/budgets")
    Map<String,List<Plans.Budget>> budgets(@AuthenticationPrincipal SessionPrincipal user,@RequestParam(required=false) String month) {
        return Map.of("items",plans.budgets(user.userId(),month));
    }
    @PostMapping("/budgets")
    @ResponseStatus(HttpStatus.CREATED)
    Plans.Budget createBudget(@AuthenticationPrincipal SessionPrincipal user,@Valid @RequestBody Plans.BudgetInput value) {
        return plans.saveBudget(user,null,0,value);
    }
    @PatchMapping("/budgets/{id}")
    Plans.Budget updateBudget(@AuthenticationPrincipal SessionPrincipal user,@PathVariable UUID id,
            @RequestHeader(value="If-Match",required=false) String tag,@Valid @RequestBody Plans.BudgetInput value) {
        return plans.saveBudget(user,id,version(tag),value);
    }
    @DeleteMapping("/budgets/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteBudget(@AuthenticationPrincipal SessionPrincipal user,@PathVariable UUID id,
            @RequestHeader(value="If-Match",required=false) String tag) { plans.deleteBudget(user,id,version(tag)); }

    @GetMapping("/savings-goals")
    Map<String,List<Plans.Goal>> goals(@AuthenticationPrincipal SessionPrincipal user) {
        return Map.of("items",plans.goals(user.userId()));
    }
    @PostMapping("/savings-goals")
    @ResponseStatus(HttpStatus.CREATED)
    Plans.Goal createGoal(@AuthenticationPrincipal SessionPrincipal user,@Valid @RequestBody Plans.GoalInput value) {
        return plans.saveGoal(user,null,0,value);
    }
    @PatchMapping("/savings-goals/{id}")
    Plans.Goal updateGoal(@AuthenticationPrincipal SessionPrincipal user,@PathVariable UUID id,
            @RequestHeader(value="If-Match",required=false) String tag,@Valid @RequestBody Plans.GoalInput value) {
        return plans.saveGoal(user,id,version(tag),value);
    }
    @DeleteMapping("/savings-goals/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteGoal(@AuthenticationPrincipal SessionPrincipal user,@PathVariable UUID id,
            @RequestHeader(value="If-Match",required=false) String tag) { plans.deleteGoal(user,id,version(tag)); }
    @GetMapping("/savings-goals/{id}/contributions")
    Map<String,List<Plans.Contribution>> contributions(@AuthenticationPrincipal SessionPrincipal user,@PathVariable UUID id) {
        return Map.of("items",plans.contributions(user.userId(),id));
    }
    @PostMapping("/savings-goals/{id}/contributions")
    @ResponseStatus(HttpStatus.CREATED)
    Plans.Goal contribute(@AuthenticationPrincipal SessionPrincipal user,@PathVariable UUID id,
            @RequestHeader(value="If-Match",required=false) String tag,@Valid @RequestBody Plans.ContributionInput value) {
        return plans.contribute(user,id,version(tag),value);
    }
    @DeleteMapping("/savings-goals/{id}/contributions/{entry}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeContribution(@AuthenticationPrincipal SessionPrincipal user,@PathVariable UUID id,@PathVariable UUID entry,
            @RequestHeader(value="If-Match",required=false) String tag) {
        plans.removeContribution(user,id,entry,version(tag));
    }
    @GetMapping("/subscriptions")
    Map<String,List<Recurring.Subscription>> subscriptions(@AuthenticationPrincipal SessionPrincipal user,
            @RequestParam(required=false) Recurring.State state) { return Map.of("items",recurring.list(user.userId(),state)); }
    @PatchMapping("/subscriptions/{id}")
    Recurring.Subscription review(@AuthenticationPrincipal SessionPrincipal user,@PathVariable UUID id,
            @RequestHeader(value="If-Match",required=false) String tag,@Valid @RequestBody Recurring.Review value) {
        return recurring.review(user,id,version(tag),value);
    }

    private static long version(String value) {
        if(value==null || !value.matches("\"[0-9]{1,18}\"")) {
            throw new ApiFailure(HttpStatus.PRECONDITION_REQUIRED,"REVISION_REQUIRED","Send the latest record revision.");
        }
        return Long.parseLong(value.substring(1,value.length()-1));
    }

    @ExceptionHandler(ApiFailure.class)
    ProblemDetail failure(ApiFailure error,HttpServletRequest req,HttpServletResponse res) {
        return ApiProblems.create(req,res,error.status,error.code,error.getMessage());
    }
    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MethodArgumentNotValidException.class,
        HttpMessageNotReadableException.class})
    ProblemDetail requestError(HttpServletRequest req,HttpServletResponse res) {
        return ApiProblems.create(req,res,HttpStatus.BAD_REQUEST,"INVALID_REQUEST","Check the submitted planning values.");
    }
    @ExceptionHandler(DataAccessException.class)
    ProblemDetail storageError(HttpServletRequest req,HttpServletResponse res) {
        return ApiProblems.create(req,res,HttpStatus.SERVICE_UNAVAILABLE,"DEPENDENCY_UNAVAILABLE","Planning data is temporarily unavailable.");
    }
}
