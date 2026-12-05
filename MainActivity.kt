                "launchGame" -> {
                    val path = call.argument<String>("path")
                    val resolution = call.argument<String>("resolution") ?: "960x544"
                    val frameskip = call.argument<String>("frameskip") ?: "0"
                    val autoFrameskip = call.argument<String>("autoFrameskip") ?: "disabled"
                    val cheats = call.argument<String>("cheats") ?: "disabled"
                    val touchOpacity = call.argument<Double>("touchOpacity") ?: 0.5
                    val touchScale = call.argument<Double>("touchScale") ?: 1.0

                    if (path != null) {
                        val intent = Intent(this, EmulatorActivity::class.java).apply {
                            putExtra("ROM_PATH", path)
                            putExtra("RESOLUTION", resolution)
                            putExtra("FRAMESKIP", frameskip)
                            putExtra("AUTO_FRAMESKIP", autoFrameskip)
                            putExtra("CHEATS", cheats)
                            putExtra("TOUCH_OPACITY", touchOpacity.toFloat())
                            putExtra("TOUCH_SCALE", touchScale.toFloat())
                        }
                        startActivity(intent)
                        result.success(true)
                    } else {
                        result.error("INVALID_PATH", "مسار اللعبة غير صالح", null)
                    }
                }
