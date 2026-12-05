package org.smeasy.shell.actions;

/*
 * Copyright (c) 2026-2027 SMEasy Runtime
 *
 * This library, SMEasy Runtime and API for ServiceNow and BMC Helix,
 * is free software ("Licensed Software"); you can redistribute it and/or modify it under the
 * terms of the GNU Lesser General Public License as published by the Free Software Foundation;
 * either version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * including but not limited to, the implied warranty of MERCHANTABILITY, NONINFRINGEMENT,
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public License for more details.
 */

import org.smeasy.shell.ShellAction;
import org.smeasy.shell.ShellContext;
import org.smeasy.shell.ShellException;
import org.smeasy.shell.ShellOptions;
import org.smeasy.shell.ShellProgress;
import org.smeasy.shell.ShellResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <code>flow</code>: runs several actions one after the other; the result of every step is a variable for the next
 * ones. Usually written as a job file and started with <code>run</code>:
 * <pre>
 * action          = flow
 * steps           = caller, ticket
 * caller.action   = search
 * caller.config     = pdi
 * caller.item     = sys_user
 * caller.Q.email  = ${email}
 * caller.limit    = 1
 * ticket.action   = data
 * ticket.when     = caller.count == 1
 * ticket.config     = pdi
 * ticket.item     = incident
 * ticket.op       = create
 * ticket.D.caller_id = ${caller.first.$id}
 * </pre>
 * <ul>
 * 	<li>the options of a step carry its name as prefix; <code>&lt;step&gt;.when</code> (JEXL) skips the step when false,
 * 	<code>&lt;step&gt;.onerror = continue</code> goes on after a failure (default <code>stop</code>),
 * 	<code>&lt;step&gt;.set.&lt;var&gt; = &lt;template&gt;</code> sets a variable before the step;</li>
 * 	<li>the options of the flow without a dot (and those given on the command line of <code>run</code>) are
 * 	variables of all steps: <code>${email}</code>;</li>
 * 	<li>after a step, the variable <code>&lt;step&gt;</code> holds <code>status</code> (<code>done</code>,
 * 	<code>skipped</code>, <code>failed</code>), <code>error</code>, <code>records</code>, <code>processed</code>,
 * 	<code>errors</code> and the outputs of the action: <code>count</code>, <code>total</code>, <code>items</code>,
 * 	<code>first</code> (search), <code>count</code> (count), <code>found</code>, <code>item</code> (read),
 * 	<code>ids</code>, <code>last</code> (data, import with data), <code>attributes</code> (describe),
 * 	<code>product</code>, <code>version</code>, ... (info), <code>file</code> (export).</li>
 * </ul>
 */
public final class FlowAction implements ShellAction
{
	private static final Logger log = LoggerFactory.getLogger(FlowAction.class);

	@Override
	public String name()
	{
		return "flow";
	}

	@Override
	public String description()
	{
		return "Run several actions in sequence; each step uses the results of the previous ones";
	}

	@Override
	public String usage()
	{
		return "flow -steps a,b,... -a.action <action> -a.<option> <value> ... (usually a job file: run flow.properties)\n"
				+ "  -steps <a,b>        step names, in order (no dots)\n"
				+ "  -<step>.action      action of the step; -<step>.<option> its options (e.g. -a.config pdi, -a.D.state=2)\n"
				+ "  -<step>.when        JEXL condition on the variables, the step is skipped when false (e.g. a.count > 0)\n"
				+ "  -<step>.onerror     stop (default) or continue\n"
				+ "  -<step>.set.<var>   template evaluated before the step into a variable\n"
				+ "  -<name> <value>     options without a dot are variables of all steps: ${name}\n"
				+ "  -progress           a line per step done; the steps report their progress too (-progress.every <n>)\n"
				+ "Results: ${a.status}, ${a.records}, ${a.processed}, ${a.errors}, ${a.count}, ${a.first.$id}, ${a.items.0.number},\n"
				+ "  ${a.last.$id}, ${a.ids}, ${a.item.<attr>}, ${a.version}, ...\n"
				+ "Example job file:\n"
				+ "  action = flow\n"
				+ "  steps = caller, ticket\n"
				+ "  caller.action = search\n"
				+ "  caller.config = pdi\n"
				+ "  caller.item = sys_user\n"
				+ "  caller.Q.email = ${email}\n"
				+ "  ticket.action = data\n"
				+ "  ticket.when = caller.count == 1\n"
				+ "  ticket.config = pdi\n"
				+ "  ticket.item = incident\n"
				+ "  ticket.op = create\n"
				+ "  ticket.D.caller_id = ${caller.first.$id}\n"
				+ "Run: run new-ticket.properties -email ana@example.com";
	}

	@Override
	public ShellResult run(ShellOptions options, ShellContext context)
	{
		long start = System.currentTimeMillis();
		List<String> steps = options.getList("steps");
		if (steps.isEmpty()) throw new ShellException("Option -steps is required");

		ShellContext scope = context;
		for (String key : options.keys())
		{
			if (!key.contains(".") && !key.equals("steps")) scope = scope.with(key, options.get(key));
		}

		Map<String, Object> results = new LinkedHashMap<>();
		List<List<String>> summary = new ArrayList<>();
		ShellResult total = ShellResult.NONE;
		ShellProgress progress = ShellProgress.of(options, context, "flow", 1);
		int index = 0;

		for (String step : steps)
		{
			if (step.contains(".")) throw new ShellException("Step name '" + step + "' must not contain a dot");

            if (context.interrupted())
			{
				context.out().println("Interrupted");
				break;
			}

			String action = options.get(step + ".action");
			if (action == null) throw new ShellException("Step '" + step + "' has no action (-" + step + ".action)");

			for (Map.Entry<String, String> set : options.pairs(step + ".set.").entrySet())
			{
				scope = scope.with(set.getKey(), scope.value(set.getValue()));
			}

			// the lines of a step start with [step], between a line of start and a line of end
			Map<String, Object> outcome = new LinkedHashMap<>();
			if (index > 0) context.out().println();
			java.io.PrintStream console = ActionUtility.prefixed(context.out(), "[" + step + "] ");
			long begin = System.currentTimeMillis();
			if (!scope.test(options.get(step + ".when")))
			{
				outcome.put("status", "skipped");
				summary.add(Arrays.asList(step, action, "skipped", "", "", ""));
				console.println("Step " + (index + 1) + "/" + steps.size() + " " + step + ": " + action + " skipped (when is false)");
			}
			else
			{
				console.println("Step " + (index + 1) + "/" + steps.size() + " " + step + ": " + action);
				try
				{
					ShellResult result = context.shell().run(scope.withOut(console), action, stepOptions(options, step));
					console.println("Step " + step + " done" + ActionUtility.counters(result, begin));
					outcome.putAll(result.outputs());
					outcome.put("status", "done");
					outcome.put("records", result.records());
					outcome.put("processed", result.processed());
					outcome.put("errors", result.errors());

                    total = total.plus(new ShellResult(result.records(), result.processed(), result.errors()));
					summary.add(Arrays.asList(step, action, "done", String.valueOf(result.records()), String.valueOf(result.processed()),
							String.valueOf(result.errors())));
				}
				catch (RuntimeException e)
				{
					outcome.put("status", "failed");
					outcome.put("error", e.getMessage());
					summary.add(Arrays.asList(step, action, "failed", "", "", ""));
					console.println("Step " + step + " failed: " + e.getMessage());
					console.close();
					if (!"continue".equalsIgnoreCase(options.get(step + ".onerror", "stop")))
					{
						print(context, summary, start);
						throw new ShellException("Step '" + step + "' failed: " + e.getMessage(), e);
					}

					log.debug("Step {} failed", step, e);
				}
			}
			console.close();

			results.put(step, outcome);
			scope = scope.with(step, outcome);
			index++;

            if (progress != null)
			{
				progress.step("step " + index + "/" + steps.size() + " '" + step + "' " + outcome.get("status")
						+ (outcome.containsKey("records") ? " (" + outcome.get("records") + " read, " + outcome.get("processed") + " processed, " + outcome.get("errors") + " error(s))" : ""));
			}
		}

		print(context, summary, start);
		return total.with("steps", results);
	}

	private static ShellOptions stepOptions(ShellOptions options, String step)
	{
		String prefix = step + ".";
		ShellOptions own = new ShellOptions();
		for (String key : options.keys())
		{
			if (!key.startsWith(prefix)) continue;

			String name = key.substring(prefix.length());
			if (name.equals("action") || name.equals("when") || name.equals("onerror") || name.startsWith("set.")) continue;
			own.set(name, options.get(key));
		}

		// -progress of the flow: the steps report their progress too, unless a step says otherwise
		if (options.flag(ShellProgress.OPTION) && !own.has(ShellProgress.OPTION))
		{
			own.set(ShellProgress.OPTION, "true");
			if (options.has(ShellProgress.OPTION + ".every") && !own.has(ShellProgress.OPTION + ".every"))
			{
				own.set(ShellProgress.OPTION + ".every", options.get(ShellProgress.OPTION + ".every"));
			}
		}
		return own;
	}

	private static void print(ShellContext context, List<List<String>> summary, long start)
	{
		if (context.isNested()) return;

		long millis = System.currentTimeMillis() - start;
		context.out().println();
		ActionUtility.table(context.out(), Arrays.asList("Step", "Action", "Status", "Records", "Processed", "Errors"), summary);
		context.out().println("flow: " + summary.size() + " step(s), " + String.format("%d.%03ds", millis / 1000, millis % 1000));
	}
}
