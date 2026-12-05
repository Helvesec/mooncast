-- Drives Safari for a playback trial through accessibility only: no key is ever typed, so
-- nothing can land in whatever application is in front.
--   osascript safari.applescript open URL        opens URL in a new window; prints the window's id
--   osascript safari.applescript front           puts Safari in front
--   osascript safari.applescript locate NAME     finds the button NAME in the bench window: x,y,width,height
--   osascript safari.applescript press NAME      presses that button (AXPress)
--   osascript safari.applescript routes          lists the AirPlay targets of the menu that is open
--   osascript safari.applescript pick NAME       presses the target called exactly NAME in that menu
--   osascript safari.applescript close ID        closes the window with that id, and no other
--
-- To hand the video of the bench page over: open the page while another application is
-- in front, press "AirPlay bench video", wait two seconds, front, then pick the receiver
-- (safari-handoff.sh does it). Measured on macOS 26.5 with Safari 26.5:
--   * the menu of targets is a popover of Safari's window, filled by a service of the
--     system, whose rows are a cell with the name of the target and a checkbox;
--   * a press made while Safari is in front asks WebKit for the menu, and no menu comes
--     up; a press made while Safari is behind is kept, and the menu comes up when Safari
--     is put in front, unless its window is raised or pressed again meanwhile;
--   * "pick" presses the checkbox of one row and of no other: another receiver of the
--     network may be in the same list.

on benchWindow()
	tell application "System Events"
		tell process "Safari"
			return (first window whose name contains "Bench")
		end tell
	end tell
end benchWindow

on run argv
	set todo to item 1 of argv
	if todo is "open" then
		tell application "Safari"
			make new document with properties {URL:(item 2 of argv)}
			return id of front window
		end tell
	else if todo is "close" then
		tell application "Safari"
			close (every window whose id is ((item 2 of argv) as integer))
		end tell
		return "closed"
	else if todo is "front" then
		-- Nothing but the activation: raising the window takes the menu of targets away.
		tell application "Safari" to activate
		delay 1.5
		tell application "System Events"
			tell process "Safari"
				return "front: " & frontmost
			end tell
		end tell
	end if
	tell application "System Events"
		tell process "Safari"
			set w to (first window whose name contains "Bench")
			if todo is "routes" or todo is "pick" then
				set wanted to ""
				if todo is "pick" then set wanted to item 2 of argv
				set found to {}
				-- The popover comes up a moment after the press: look a few times.
				repeat 15 times
					set inPopover to false
					set rowName to ""
					set everything to entire contents of w
					repeat with i from 1 to (count of everything)
						set e to item i of everything
						try
							set r to role of e
							if r is "AXPopover" then set inPopover to true
							if inPopover and r is "AXCell" then set rowName to description of e
							if inPopover and r is "AXCheckBox" then
								set end of found to rowName & "=" & (value of e)
								if todo is "pick" and rowName is wanted then
									perform action "AXPress" of e
									return "picked " & rowName
								end if
							end if
						end try
					end repeat
					if (count of found) > 0 then exit repeat
					delay 0.3
				end repeat
				if todo is "pick" then error "No target called " & wanted & " among " & (found as text)
				set AppleScript's text item delimiters to linefeed
				return found as text
			end if
			set wanted to item 2 of argv
			set target to missing value
			-- The page's elements come and go while it loads: look a few times.
			repeat 10 times
				set everything to entire contents of w
				repeat with i from 1 to (count of everything)
					set e to item i of everything
					try
						if (role of e) is "AXButton" and (name of e) is wanted then
							set target to e
							exit repeat
						end if
					end try
				end repeat
				if target is not missing value then exit repeat
				delay 0.3
			end repeat
			if target is missing value then error "No button called " & wanted
			set p to position of target
			set s to size of target
			set place to ((item 1 of p) as text) & "," & (item 2 of p) & "," & (item 1 of s) & "," & (item 2 of s)
			if todo is "locate" then return place
			if todo is "press" then
				perform action "AXPress" of target
				return "pressed " & wanted & " at " & place
			end if
		end tell
	end tell
	error "Unknown command " & todo
end run
