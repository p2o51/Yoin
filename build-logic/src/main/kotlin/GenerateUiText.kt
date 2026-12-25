import com.gpo.yoin.strings.UiTextSources
import com.gpo.yoin.strings.readAndroidStrings
import com.gpo.yoin.strings.translationProblems
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * One set of texts for the shared UI. They are written as Android string resources in the module's `src/sharedRes`
 * (`values` English, `values-zh-rCN` Chinese). Android uses them as its resources; the desktop gets the same texts
 * compiled in; common code reads both with `uiText(UiText.name)`. A missing or empty translation, or one with other
 * placeholders, fails the build.
 */
class UiTextPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.tasks.register("generateUiText", GenerateUiText::class.java) {
            res.set(target.layout.projectDirectory.dir("src/sharedRes"))
            val out = target.layout.buildDirectory.dir("generated/uiText")
            common.set(out.map { it.dir("common") })
            android.set(out.map { it.dir("android") })
            jvm.set(out.map { it.dir("jvm") })
        }
    }
}

@CacheableTask
abstract class GenerateUiText : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val res: DirectoryProperty

    @get:Input
    abstract val packageName: Property<String>

    /** The module's Android `R`, fully qualified. */
    @get:Input
    abstract val rClass: Property<String>

    @get:OutputDirectory
    abstract val common: DirectoryProperty

    @get:OutputDirectory
    abstract val android: DirectoryProperty

    @get:OutputDirectory
    abstract val jvm: DirectoryProperty

    @TaskAction
    fun generate() {
        val english = readAndroidStrings(res.get().dir("values").asFile)
        val chinese = readAndroidStrings(res.get().dir("values-zh-rCN").asFile)
        val problems = translationProblems(english, chinese)
        if (problems.isNotEmpty()) throw GradleException("The shared UI's texts:\n${problems.joinToString("\n")}")
        val sources = UiTextSources(packageName.get(), rClass.get())
        write(common, "UiText.kt", sources.common(english))
        write(android, "UiTextIds.kt", sources.android(english))
        write(jvm, "UiTexts.kt", sources.jvm(english, chinese))
    }

    private fun write(dir: DirectoryProperty, name: String, text: String) {
        dir.get().asFile.apply { mkdirs() }.resolve(name).writeText(text)
    }
}
