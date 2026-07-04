import type { ExtensionAPI, ExtensionCommandContext } from "@earendil-works/pi-coding-agent";
import { existsSync } from "node:fs";
import { readdir, readFile, stat } from "node:fs/promises";
import { join, relative } from "node:path";
import { spawn } from "node:child_process";

type RunResult = {
	command: string;
	code: number | null;
	stdout: string;
	stderr: string;
	timedOut: boolean;
};

const MAX_OUTPUT = 18_000;

export default function kotlinAndroidTools(pi: ExtensionAPI) {
	registerProjectInfo(pi);
	registerDoctor(pi);
	registerGradle(pi);
	registerAndroid(pi);
}

function registerProjectInfo(pi: ExtensionAPI) {
	const handler = async (_args: string, ctx: ExtensionCommandContext) => {
		const info = await collectProjectInfo(ctx.cwd);
		show(ctx, "Kotlin/Android project info", info);
	};

	pi.registerCommand("project-info", {
		description: "Summarize Kotlin/Android/KMP Gradle project structure",
		handler,
	});
	pi.registerCommand("kotlin-project-info", {
		description: "Alias for /project-info",
		handler,
	});
}

function registerDoctor(pi: ExtensionAPI) {
	const handler = async (_args: string, ctx: ExtensionCommandContext) => {
		const lines: string[] = [];
		lines.push("# Android/Kotlin doctor");
		lines.push("");
		lines.push(await checkCommand(ctx.cwd, "java", ["-version"], "Java"));
		lines.push(await checkGradle(ctx.cwd));
		lines.push(await checkCommand(ctx.cwd, "adb", ["version"], "ADB"));
		lines.push(await checkCommand(ctx.cwd, "emulator", ["-version"], "Android emulator"));
		lines.push(await checkCommand(ctx.cwd, "sdkmanager", ["--version"], "Android sdkmanager"));
		lines.push(await checkCommand(ctx.cwd, "xcodebuild", ["-version"], "Xcode", true));
		lines.push("");
		lines.push(`ANDROID_HOME: ${process.env.ANDROID_HOME || "not set"}`);
		lines.push(`ANDROID_SDK_ROOT: ${process.env.ANDROID_SDK_ROOT || "not set"}`);
		lines.push(`JAVA_HOME: ${process.env.JAVA_HOME || "not set"}`);
		lines.push("");
		const devices = await run("adb", ["devices"], ctx.cwd, 8_000);
		lines.push("## adb devices");
		lines.push(block(trimOutput(devices.stdout || devices.stderr || "adb devices produced no output")));
		show(ctx, "Android/Kotlin doctor", lines.join("\n"));
	};

	pi.registerCommand("doctor", {
		description: "Check Java, Gradle, Android SDK/ADB/emulator, and Xcode availability",
		handler,
	});
	pi.registerCommand("android-doctor", {
		description: "Alias for /doctor",
		handler,
	});
}

function registerGradle(pi: ExtensionAPI) {
	const syncHandler = async (_args: string, ctx: ExtensionCommandContext) => {
		const gradle = gradleCommand(ctx.cwd);
		if (!gradle) return show(ctx, "Gradle sync", "No Gradle wrapper or gradle executable found.");
		const result = await run(gradle.command, [...gradle.prefixArgs, "help", "--no-daemon"], ctx.cwd, 120_000);
		showRun(ctx, "Gradle sync: help", result);
	};

	pi.registerCommand("sync", {
		description: "Lightweight Gradle sync equivalent: run Gradle help and show output",
		handler: syncHandler,
	});
	pi.registerCommand("gradle-sync", {
		description: "Alias for /sync",
		handler: syncHandler,
	});

	pi.registerCommand("tasks", {
		description: "List Gradle tasks (--all if argument is all)",
		handler: async (args, ctx) => {
			const gradle = gradleCommand(ctx.cwd);
			if (!gradle) return show(ctx, "Gradle tasks", "No Gradle wrapper or gradle executable found.");
			const taskArgs = ["tasks", args.trim() === "all" ? "--all" : "", "--no-daemon"].filter(Boolean);
			showRun(ctx, "Gradle tasks", await run(gradle.command, [...gradle.prefixArgs, ...taskArgs], ctx.cwd, 120_000));
		},
	});

	pi.registerCommand("gradle", {
		description: "Run a Gradle task, e.g. /gradle build or /gradle :shared:compileKotlinMetadata",
		getArgumentCompletions: (prefix) => ["help", "tasks", "build", "test", "assembleDebug", "connectedAndroidTest", "clean"]
			.filter((x) => x.startsWith(prefix))
			.map((value) => ({ value, label: value })),
		handler: async (args, ctx) => {
			const gradle = gradleCommand(ctx.cwd);
			if (!gradle) return show(ctx, "Gradle", "No Gradle wrapper or gradle executable found.");
			const taskArgs = splitArgs(args.trim());
			if (taskArgs.length === 0) return show(ctx, "Gradle", "Usage: /gradle <task> [args...]\nExample: /gradle build");
			showRun(ctx, `Gradle: ${taskArgs.join(" ")}`, await run(gradle.command, [...gradle.prefixArgs, ...taskArgs, "--no-daemon"], ctx.cwd, 10 * 60_000));
		},
	});
	pi.registerCommand("run-gradle", {
		description: "Alias for /gradle",
		handler: async (args, ctx) => {
			const gradle = gradleCommand(ctx.cwd);
			if (!gradle) return show(ctx, "Gradle", "No Gradle wrapper or gradle executable found.");
			const taskArgs = splitArgs(args.trim());
			if (taskArgs.length === 0) return show(ctx, "Gradle", "Usage: /run-gradle <task> [args...]");
			showRun(ctx, `Gradle: ${taskArgs.join(" ")}`, await run(gradle.command, [...gradle.prefixArgs, ...taskArgs, "--no-daemon"], ctx.cwd, 10 * 60_000));
		},
	});
}

function registerAndroid(pi: ExtensionAPI) {
	pi.registerCommand("android-run", {
		description: "Build a debug APK and install it on the first connected device. Optional: /android-run :appModule",
		handler: async (args, ctx) => {
			const gradle = gradleCommand(ctx.cwd);
			if (!gradle) return show(ctx, "Android run", "No Gradle wrapper or gradle executable found.");
			const module = args.trim().replace(/:$/, "");
			const assembleTask = module ? `${module}:assembleDebug` : "assembleDebug";
			const build = await run(gradle.command, [...gradle.prefixArgs, assembleTask, "--no-daemon"], ctx.cwd, 10 * 60_000);
			if (build.code !== 0) return showRun(ctx, `Android run: ${assembleTask}`, build);
			const apks = await findApks(ctx.cwd);
			const apk = apks.find((p) => module ? p.includes(module.replace(/^:/, "").replace(/:/g, "/")) : true) ?? apks[0];
			if (!apk) return show(ctx, "Android run", `Build succeeded, but no debug APK was found.\n\n${formatRun(build)}`);
			const devices = await run("adb", ["devices"], ctx.cwd, 8_000);
			const install = await run("adb", ["install", "-r", apk], ctx.cwd, 120_000);
			show(ctx, "Android run", [`# Android run`, `Built: ${assembleTask}`, `APK: ${relative(ctx.cwd, apk)}`, "", "## devices", block(devices.stdout || devices.stderr), "", "## install", block(formatRun(install))].join("\n"));
		},
	});

	pi.registerCommand("logcat", {
		description: "Capture current Android logcat buffer. Args: errors | package <name> | raw <adb logcat args>",
		handler: async (args, ctx) => {
			const parts = splitArgs(args.trim());
			let adbArgs = ["logcat", "-d"];
			if (parts[0] === "errors") adbArgs = ["logcat", "-d", "*:E"];
			else if (parts[0] === "package" && parts[1]) adbArgs = ["shell", "pidof", parts[1]];
			else if (parts[0] === "raw") adbArgs = ["logcat", "-d", ...parts.slice(1)];
			const first = await run("adb", adbArgs, ctx.cwd, 30_000);
			if (parts[0] === "package" && parts[1] && first.code === 0 && first.stdout.trim()) {
				const pid = first.stdout.trim().split(/\s+/)[0];
				return showRun(ctx, `Logcat package ${parts[1]}`, await run("adb", ["logcat", "-d", "--pid", pid], ctx.cwd, 30_000));
			}
			showRun(ctx, "Logcat", first);
		},
	});
}

async function collectProjectInfo(cwd: string): Promise<string> {
	const files = await findFiles(cwd, (p) => !p.includes("/build/") && !p.includes("/node_modules/"), ".gradle.kts", ".gradle");
	const settingsPath = ["settings.gradle.kts", "settings.gradle"].map((f) => join(cwd, f)).find(existsSync);
	const settings = settingsPath ? await readFile(settingsPath, "utf8") : "";
	const modules = [...settings.matchAll(/include\(([^)]*)\)/g)].flatMap((m) => [...m[1].matchAll(/["'](:[^"']+)["']/g)].map((x) => x[1]));
	const lines = ["# Kotlin/Android project info", ""];
	lines.push(`Gradle files: ${files.length}`);
	if (settingsPath) lines.push(`Settings: ${relative(cwd, settingsPath)}`);
	if (modules.length) lines.push(`Modules: ${modules.join(", ")}`);
	lines.push("");
	for (const file of files) {
		const text = await readFile(file, "utf8");
		const plugins = [...text.matchAll(/id\(["']([^"']+)["']\)|alias\([^)]*libs\.plugins\.([^)]+)\)/g)].map((m) => m[1] || `libs.plugins.${m[2]}`);
		const targets = ["androidTarget", "android", "jvm", "ios", "iosArm64", "iosSimulatorArm64", "js", "wasmJs", "macosArm64", "macosX64"].filter((t) => new RegExp(`\\b${t}\\s*\\(`).test(text));
		const sourceSets = [...text.matchAll(/\b(commonMain|commonTest|androidMain|androidUnitTest|iosMain|jvmMain|jsMain|desktopMain)\b/g)].map((m) => m[1]);
		const compileSdk = text.match(/compileSdk\s*=\s*(\d+)/)?.[1] ?? text.match(/compileSdk\s+(\d+)/)?.[1];
		const minSdk = text.match(/minSdk\s*=\s*(\d+)/)?.[1] ?? text.match(/minSdk\s+(\d+)/)?.[1];
		lines.push(`## ${relative(cwd, file)}`);
		if (plugins.length) lines.push(`Plugins: ${unique(plugins).join(", ")}`);
		if (targets.length) lines.push(`KMP/targets: ${unique(targets).join(", ")}`);
		if (sourceSets.length) lines.push(`Source sets: ${unique(sourceSets).join(", ")}`);
		if (compileSdk || minSdk) lines.push(`Android SDK: compile=${compileSdk ?? "?"}, min=${minSdk ?? "?"}`);
		lines.push("");
	}
	return lines.join("\n").trim();
}

async function checkGradle(cwd: string): Promise<string> {
	const gradle = gradleCommand(cwd);
	if (!gradle) return "❌ Gradle: no ./gradlew and no gradle on PATH";
	const r = await run(gradle.command, [...gradle.prefixArgs, "--version"], cwd, 20_000);
	return `${r.code === 0 ? "✅" : "❌"} Gradle: ${firstMatchingLine(r.stdout || r.stderr, /Gradle\s+[\d.]+/) || firstLine(r.stdout || r.stderr)}`;
}

async function checkCommand(cwd: string, command: string, args: string[], label: string, optional = false): Promise<string> {
	const r = await run(command, args, cwd, 10_000);
	const ok = r.code === 0;
	return `${ok ? "✅" : optional ? "⚪" : "❌"} ${label}: ${ok ? firstLine(r.stdout || r.stderr) : "not available"}`;
}

function gradleCommand(cwd: string): { command: string; prefixArgs: string[] } | null {
	const wrapper = join(cwd, process.platform === "win32" ? "gradlew.bat" : "gradlew");
	if (existsSync(wrapper)) return { command: wrapper, prefixArgs: [] };
	return { command: "gradle", prefixArgs: [] };
}

function run(command: string, args: string[], cwd: string, timeoutMs: number): Promise<RunResult> {
	return new Promise((resolve) => {
		const child = spawn(command, args, { cwd, env: process.env });
		let stdout = "";
		let stderr = "";
		let timedOut = false;
		const timer = setTimeout(() => {
			timedOut = true;
			child.kill("SIGTERM");
		}, timeoutMs);
		child.stdout.on("data", (d) => { stdout = trimOutput(stdout + d.toString()); });
		child.stderr.on("data", (d) => { stderr = trimOutput(stderr + d.toString()); });
		child.on("error", (error) => {
			clearTimeout(timer);
			resolve({ command: [command, ...args].join(" "), code: 127, stdout, stderr: stderr + error.message, timedOut });
		});
		child.on("close", (code) => {
			clearTimeout(timer);
			resolve({ command: [command, ...args].join(" "), code, stdout, stderr, timedOut });
		});
	});
}

async function findFiles(root: string, descend: (path: string) => boolean, ...suffixes: string[]): Promise<string[]> {
	const out: string[] = [];
	async function walk(dir: string) {
		if (!descend(dir)) return;
		let entries: string[] = [];
		try { entries = await readdir(dir); } catch { return; }
		for (const entry of entries) {
			const path = join(dir, entry);
			let s;
			try { s = await stat(path); } catch { continue; }
			if (s.isDirectory()) await walk(path);
			else if (suffixes.some((suffix) => path.endsWith(suffix))) out.push(path);
		}
	}
	await walk(root);
	return out.sort();
}

async function findApks(root: string): Promise<string[]> {
	return findFiles(
		root,
		(path) => !path.includes("/node_modules/") && !path.includes("/.gradle/") && !path.includes("/.git/"),
		".apk",
	);
}

function showRun(ctx: ExtensionCommandContext, title: string, result: RunResult) {
	show(ctx, title, formatRun(result));
}

function show(ctx: ExtensionCommandContext, title: string, text: string) {
	if (ctx.hasUI) {
		ctx.ui.setWidget(`kotlin-android:${title}`, [text]);
		ctx.ui.notify(`${title} complete`, "info");
	} else {
		console.log(text);
	}
}

function formatRun(r: RunResult): string {
	const status = r.timedOut ? "timed out" : `exit ${r.code}`;
	return [`$ ${r.command}`, `Status: ${status}`, "", r.stdout && `## stdout\n${block(r.stdout)}`, r.stderr && `## stderr\n${block(r.stderr)}`].filter(Boolean).join("\n");
}

function block(s: string): string {
	return "```\n" + trimOutput(s).trimEnd() + "\n```";
}

function trimOutput(s: string): string {
	if (s.length <= MAX_OUTPUT) return s;
	return s.slice(0, 4_000) + `\n\n… output truncated …\n\n` + s.slice(-MAX_OUTPUT + 4_000);
}

function firstLine(s: string): string {
	return (s || "").trim().split(/\r?\n/).find(Boolean) || "available";
}

function firstMatchingLine(s: string, pattern: RegExp): string | undefined {
	return (s || "").trim().split(/\r?\n/).find((line) => pattern.test(line));
}

function unique<T>(items: T[]): T[] {
	return [...new Set(items)];
}

function splitArgs(input: string): string[] {
	const matches = input.match(/(?:[^\s"']+|"[^"]*"|'[^']*')+/g) ?? [];
	return matches.map((x) => x.replace(/^(["'])(.*)\1$/, "$2"));
}
