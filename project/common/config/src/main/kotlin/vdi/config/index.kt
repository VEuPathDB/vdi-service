@file:JvmName("EntryPoint")
package vdi.config

import com.fasterxml.jackson.databind.exc.MismatchedInputException
import com.fasterxml.jackson.databind.node.ObjectNode
import com.fasterxml.jackson.module.kotlin.convertValue
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import java.nio.file.Path
import java.util.jar.Manifest
import kotlin.io.path.Path
import kotlin.io.path.readText
import vdi.config.parse.ConfigurationException
import vdi.config.parse.serde.interpolateFrom
import vdi.config.raw.ManifestConfig
import vdi.json.JSON
import vdi.logging.MetaLogger
import vdi.model.field.SecretString

const val DefaultConfigPath = "/etc/vdi/config.yml"

const val DefaultFullStackSchemaPath = "/schema/config/full-config.json"

fun makeDefaultConfigPath() = Path(System.getenv("VDI_CONFIG_PATH") ?: DefaultConfigPath)

inline fun <reified T: Any> loadTypedConfig(path: Path = makeDefaultConfigPath(), schema: Path): T =
  try {
    JSON.convertValue(loadAndValidateConfig(path, schema))
  } catch (e: IllegalArgumentException) {
    when (val ex = e.cause) {
      is MismatchedInputException -> if (ex.targetType == SecretString::class.java) {
        throw ConfigurationException(ex.message!!.replace(Regex("\\('.+'\\)"), "('***')"))
      }
    }
    throw ConfigurationException(e)
  }

fun loadAndValidateConfig(path: Path, schema: Path): ObjectNode {
  MetaLogger.info("loading config from file $path")
  MetaLogger.info("loading schema from jar $schema")

  val validator = object {}.javaClass.getResourceAsStream(schema.toString())
    .let { it ?: throw ConfigurationException("failed to load config schema $schema") }
    .use { SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(it) }

  val yamlOptions = LoaderOptions().apply {
    maxAliasesForCollections = 100
  }

  val json = JSON.convertValue<ObjectNode>(Yaml(yamlOptions).load<Any>(path.readText().interpolateFrom(System.getenv())))
    .apply { remove(listOf("definitions", $$"$schema")) }

  validator.validate(json) { ctx -> ctx.executionConfig { it.formatAssertionsEnabled(true) } }

  return json
}

fun loadManifestConfig() =
  ManifestConfig::class.java.classLoader.getResourceAsStream("META-INF/MANIFEST.MF")
    .use(::Manifest)
    .let(::ManifestConfig)
