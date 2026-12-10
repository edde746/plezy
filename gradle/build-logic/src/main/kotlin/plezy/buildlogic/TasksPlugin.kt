package plezy.buildlogic

import org.gradle.api.Plugin
import org.gradle.api.Project

/** Adds nothing to the project: applying it makes this build's task types importable in the build script. */
class TasksPlugin : Plugin<Project> {
    override fun apply(project: Project) = Unit
}
