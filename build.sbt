val scala3Version = "3.7.4"

ThisBuild / organization := "com.risquanter"
ThisBuild / version      := "0.1.0-SNAPSHOT"
ThisBuild / scalaVersion := scala3Version

lazy val root = project
  .in(file("."))
  .aggregate(hdrRng.jvm, hdrRng.js)
  .settings(
    publish / skip := true
  )

lazy val hdrRng = crossProject(JVMPlatform, JSPlatform)
  .crossType(CrossType.Pure)
  .in(file("core"))
  .settings(
    name := "hdr-rng",
    libraryDependencies ++= Seq(
      "org.scalameta" %%% "munit" % "1.1.0" % Test
    )
  )
