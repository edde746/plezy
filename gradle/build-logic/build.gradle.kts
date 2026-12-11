plugins {
    `kotlin-dsl`
}

gradlePlugin {
    plugins {
        // Applying it puts build-logic's task types (GenerateRegistrations) on a build script's classpath.
        register("tasks") {
            id = "plezy.tasks"
            implementationClass = "plezy.buildlogic.TasksPlugin"
        }
    }
}
