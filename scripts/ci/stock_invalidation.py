"""Research-only bounded diagnosis of exact compile task invalidation.
Never return raw Gradle reason lines, property names, values, paths or hashes.
"""
import re
TASK=":composeApp:compileAndroidMain"
MARKER=f"Task '{TASK}' is not up-to-date because:"
LIMIT=16
MAX_LINE=4096
PROPERTY=re.compile(r"^(?:(?:Value of )?[Ii]nput|[Oo]utput) property '([^'\r\n]{1,160})'(?:\s|$)")
# Fixed labels, not arbitrary task properties. Prefixes are exact words at a
# dotted/nested or Kotlin internal mangled property boundary.
PROPERTIES={
 "generateCompilerRefIndex":"compiler_reference_index",
 "compilerOptions":"compiler_options",
 "compilerArguments":"compiler_options",
 "compilerPluginOptions":"compiler_plugins",
 "compilerPluginClasspath":"compiler_plugins",
 "defaultCompilerClasspath":"compiler_classpath",
 "compilerClasspath":"compiler_classpath",
 "classpathSnapshotProperties":"classpath_snapshot",
 "libraries":"dependency_classpath",
 "classpath":"dependency_classpath",
 "friendPaths":"dependency_classpath",
 "sources":"source_inputs",
 "sourceFiles":"source_inputs",
 "javaSources":"source_inputs",
 "incremental":"incremental_state",
 "incrementalCompilationEnabled":"incremental_state",
 "destinationDirectory":"declared_outputs",
 "outputFiles":"declared_outputs",
 "taskBuildCacheableOutputDirectory":"declared_outputs",
}
CATEGORIES=frozenset(PROPERTIES.values())|frozenset({
 "implementation","task_history","declared_outputs","previous_failure","other_unclassified",
})
def property_category(name):
 for prefix,label in PROPERTIES.items():
  if name==prefix or name.startswith(prefix+".") or name.startswith(prefix+"$"):
   return label
 return "other_unclassified"
def diagnose(lines):
 """Consume only bounded complete lines following the exact task marker.
 Return a sorted tuple of fixed category labels; no reason lines leave caller.
 """
 if not lines or lines[0].rstrip("\r\n")!=MARKER:return ()
 seen=set()
 for raw in lines[1:LIMIT+1]:
  if len(raw)>MAX_LINE:
   seen.add("other_unclassified");continue
  if raw.startswith("> Task ") or not raw.startswith((" ","\t")):break
  line=raw.strip()
  if not line:break
  match=PROPERTY.match(line)
  if match:
   seen.add(property_category(match[1]));continue
  if line.startswith(("Class path of task ","Implementation of task ","Additional action of task ")):
   seen.add("implementation")
  elif line in ("No history is available.","Task history is unavailable.") or line.startswith("No history is available"):
   seen.add("task_history")
  elif line.startswith(("Task has failed previously","Task failed previously")):
   seen.add("previous_failure")
  elif line.startswith(("Task has not declared any outputs","Output file ","Output directory ")):
   seen.add("declared_outputs")
  else:seen.add("other_unclassified")
 return tuple(sorted(seen or {"other_unclassified"}))
