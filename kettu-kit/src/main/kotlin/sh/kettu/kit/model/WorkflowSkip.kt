package sh.kettu.kit.model

// Which steps the user can leave out of a workflow. The host decides with the same rule
// (`canSkipStep` in the desktop's `shared/workflow.ts`), so a step it would refuse is not offered.

/** Its place among the steps; -1 for a step the workflow does not have, as the host counts it. */
private fun Workflow.placeOf(stepId: String): Int = steps.indexOfFirst { it.id == stepId }

private fun Workflow.isArrowBack(from: String, outcome: WorkflowOutcome): Boolean {
    val at = placeOf(from)
    return outcome.to.any { placeOf(it) <= at }
}

/**
 * The outcome a step left out passes on with: its only way forward. Null when it has none, or when
 * its outcomes lead to different places, so that the choice is the user's. An arrow back and one
 * that gives the task up are no way forward.
 */
fun Workflow.wayForward(stepId: String): WorkflowOutcome? {
    val step = steps.firstOrNull { it.id == stepId } ?: return null
    val forward = step.outcomes.filter { it.end != TaskEnd.DROPPED && !isArrowBack(step.id, it) }
    val places = forward.mapTo(HashSet()) { outcome ->
        outcome.end?.let { "end:${it.rawValue}" } ?: outcome.to.joinToString("\n")
    }
    return if (places.size == 1) forward.first() else null
}

/**
 * Whether branches come together at a step, or at one before it with only steps between that merge
 * nothing: left out themselves, or the user's own.
 */
private fun Workflow.bringsTogether(
    stepId: String,
    skipped: Set<String>,
    seen: Set<String> = emptySet(),
): Boolean {
    if (stepId in seen) return false
    val from = steps.filter { step ->
        step.outcomes.any { stepId in it.to && !isArrowBack(step.id, it) }
    }
    if (from.size > 1) return true
    return from.any { step ->
        (step.id in skipped || step.by == StepBy.YOU) && bringsTogether(step.id, skipped, seen + stepId)
    }
}

/**
 * Whether the user can leave a step out, with [skipped] left out already: it has one way forward,
 * it is not the last one left, and no step that brings branches together and splits again goes
 * without the merge it would have done.
 */
fun Workflow.canSkipStep(stepId: String, skipped: Collection<String> = emptyList()): Boolean {
    if (wayForward(stepId) == null) return false
    val out = skipped.toHashSet().apply { add(stepId) }
    if (steps.all { it.id in out }) return false
    return out.none { id -> (wayForward(id)?.to?.size ?: 0) > 1 && bringsTogether(id, out) }
}

/** The steps the user left out of a running workflow. */
val TaskSummary.skippedStepIds: List<String> get() = steps.filter { it.skipped }.map { it.id }

/** Where a step left out leads: the first step after it that is not left out; null at the end. */
fun Workflow.stepAfterSkipping(stepId: String, skipped: Collection<String> = emptyList()): String? {
    val passed = hashSetOf(stepId)
    var next = wayForward(stepId)?.to?.firstOrNull()
    while (next != null && next in skipped && passed.add(next)) {
        next = wayForward(next)?.to?.firstOrNull()
    }
    return next?.takeIf { placeOf(it) >= 0 }
}
