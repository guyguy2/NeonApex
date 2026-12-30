package com.happypuppy.neonapex.sim

object Tuning {
    // Track geometry (meters, flat Y = 0 for exact planar reflections)
    const val ROAD_HALF_WIDTH = 9.5f
    const val SHOULDER_HALF_WIDTH = 12.0f
    const val PLAYER_MAX_LATERAL = 7.4f
    const val TRACK_SAMPLES = 720
    const val ROAD_RIBBON_SEGMENTS = 540

    // Vehicle dynamics (m/s)
    const val BASE_CRUISE_SPEED = 42f
    const val MAX_NORMAL_SPEED = 66f
    const val MAX_BOOST_SPEED = 98f
    const val MIN_BRAKE_SPEED = 18f
    const val ACCEL_RATE = 18f
    const val BOOST_ACCEL_RATE = 46f
    const val BRAKE_DECEL_RATE = 44f
    const val COAST_DECEL_RATE = 14f
    const val COLLISION_SPEED_FACTOR = 0.62f

    // Steering and drift feel
    const val STEER_ACCEL = 42f
    const val STEER_MAX_LATERAL_SPEED = 14.5f
    const val STEER_DAMPING = 9.5f
    const val DRIFT_STEER_MULTIPLIER = 1.38f
    const val CENTRIFUGAL_FORCE = 0.24f
    const val MAX_VISUAL_YAW_DEG = 16f
    const val MAX_VISUAL_ROLL_DEG = 6.5f

    // Nitro system
    const val NITRO_MAX = 100f
    const val NITRO_START = 65f
    const val NITRO_DRAIN_PER_SEC = 28f
    const val NITRO_REGEN_PER_SEC = 5.5f
    const val NITRO_DRIFT_BONUS_PER_SEC = 14f
    const val BOOST_PAD_NITRO_GAIN = 34f
    const val BOOST_PAD_SPEED_IMPULSE = 22f
    const val BOOST_PAD_DURATION = 1.15f

    // World population (procedural instancing)
    const val BOOST_PAD_COUNT = 16
    const val RIVAL_COUNT = 8
    const val RIVAL_MIN_SPEED = 29f
    const val RIVAL_MAX_SPEED = 46f
    const val COLLISION_LONGITUDINAL = 4.6f
    const val COLLISION_LATERAL = 2.15f
    const val COLLISION_COOLDOWN = 0.65f

    // Procedural roadside instancing densities
    const val BUILDING_PAIRS = 115
    const val GANTRY_COUNT = 48
    const val LAMP_PAIRS = 72
    const val BOLLARD_PAIRS = 135
    const val HORIZON_SUN_X = 20f
    const val HORIZON_SUN_Y = 92f
    const val HORIZON_SUN_Z = -880f
    const val DAY_SUN_X = 140f
    const val DAY_SUN_Y = 360f
    const val DAY_SUN_Z = -720f

    // Scoring and arcade timer
    const val SCORE_PER_METER = 1.0f
    const val SCORE_BOOST_PAD = 150
    const val SCORE_CHECKPOINT = 350
    const val SCORE_PER_SECOND_REMAINING = 100f
    const val LOW_TIME_WARNING_SEC = 10f

    // Fixed-timestep simulation loop and race countdown
    const val FIXED_STEP_SEC = 1f / 60f
    const val MAX_FRAME_DT_SEC = 0.05f
    const val MAX_SUBSTEPS = 4
    const val COUNTDOWN_DURATION_SEC = 2.4f
    const val COUNTDOWN_LIGHT_SEC = 0.8f

    // 3-2-1-GO launch boost timing window (seconds relative to GO)
    const val LAUNCH_WINDOW_EARLY = -0.20f
    const val LAUNCH_WINDOW_LATE = 0.25f
    const val LAUNCH_EARLY_MASH_THRESHOLD_SEC = 0.35f
    const val LAUNCH_SPEED_IMPULSE = 16f
    const val LAUNCH_NITRO_BONUS = 20f
    const val LAUNCH_WHEELSPIN_DURATION_SEC = 0.25f
    const val LAUNCH_WHEELSPIN_ACCEL_SCALE = 0.35f

    // Near-miss & escalating combo system
    const val NEAR_MISS_LONG_RANGE = 5.2f
    const val NEAR_MISS_LAT_MIN = 2.15f
    const val NEAR_MISS_LAT_MAX = 3.95f
    const val NEAR_MISS_MIN_SPEED = 52f
    const val NEAR_MISS_NITRO_BONUS = 6f
    const val NEAR_MISS_RIVAL_COOLDOWN_SEC = 1.5f
    const val SCORE_NEAR_MISS = 200
    const val COMBO_DECAY_SEC = 4.5f
    const val COMBO_MAX_MULT = 5

    // Slipstream / drafting system
    const val DRAFT_MIN_DIST = 6f
    const val DRAFT_MAX_DIST = 32f
    const val DRAFT_LAT_TOLERANCE = 1.85f
    const val DRAFT_CHARGE_SEC = 0.45f
    const val DRAFT_DECAY_SEC = 0.35f
    const val DRAFT_SPEED_BONUS = 6.5f
    const val DRAFT_NITRO_PER_SEC = 9.5f

    // Clean-lap bonus, guardrail scrape, recovery invulnerability, and rival telegraphing
    const val SCORE_CLEAN_LAP = 500
    const val GUARDRAIL_SCRAPE_DECEL = 10f
    const val GUARDRAIL_SCRAPE_EVENT_COOLDOWN_SEC = 0.18f
    const val COLLISION_LATERAL_PUSH = 9.5f
    const val RECOVERY_INVULN_SEC = 0.95f
    const val RIVAL_TELEGRAPH_SEC = 0.65f
    const val RIVAL_LANE_CHANGE_SPEED = 4.2f
}
