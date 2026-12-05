-- Pilote Centre de contrôle > Recopie de l'écran, sans aucune frappe clavier.
--   osascript mirror.applescript list                 relève la liste des récepteurs (identifiant=état)
--   osascript mirror.applescript dump                 décrit tous les éléments du panneau ouvert
--   osascript mirror.applescript sound <nom>          choisit la sortie son (ex. "MoonCast Banc")
--   osascript mirror.applescript toggle <identifiant> clique le récepteur (démarre ou arrête la recopie)
-- L'identifiant d'un récepteur tiers est son deviceid, par exemple 02:00:00:00:0C:02.
-- Le panneau se referme dès que l'utilisateur clique ailleurs : chaque commande réessaie.

on pressControlCenter()
	tell application "System Events"
		tell process "ControlCenter"
			repeat with i from 1 to (count of (every menu bar item of menu bar 1))
				set mbi to menu bar item i of menu bar 1
				if (description of mbi) is "Centre de contrôle" then
					perform action "AXPress" of mbi
					exit repeat
				end if
			end repeat
		end tell
	end tell
end pressControlCenter

on panelIsOpen()
	tell application "System Events"
		tell process "ControlCenter"
			return (count of windows) > 0
		end tell
	end tell
end panelIsOpen

-- Ouvre le panneau puis la liste Recopie de l'écran ; rend true si la liste est affichée.
on openModule(moduleId, listPath)
	if not panelIsOpen() then pressControlCenter()
	set waited to 0
	repeat while (not panelIsOpen()) and waited < 20
		delay 0.1
		set waited to waited + 1
	end repeat
	if not panelIsOpen() then return false
	delay 0.5
	tell application "System Events"
		tell process "ControlCenter"
			try
				repeat with k in (UI elements of group 1 of window 1)
					try
						if (value of attribute "AXIdentifier" of k) is moduleId then
							perform action "AXPress" of k
							exit repeat
						end if
					end try
				end repeat
			on error
				return false
			end try
		end tell
	end tell
	set waited to 0
	repeat while waited < 25
		delay 0.1
		set waited to waited + 1
		tell application "System Events"
			tell process "ControlCenter"
				try
					if listPath is "mirroring" then
						if (count of (every checkbox of group 1 of scroll area 1 of group 1 of window 1)) > 0 then return true
					else
						if (count of (every checkbox of scroll area 1 of group 1 of window 1)) > 0 then return true
					end if
				end try
			end tell
		end tell
	end repeat
	return false
end openModule

on readList()
	tell application "System Events"
		tell process "ControlCenter"
			set ids to ""
			repeat with el in (UI elements of group 1 of scroll area 1 of group 1 of window 1)
				set r to role of el
				-- Un récepteur inactif est une case ; celui en cours de recopie, un triangle d'expansion.
				if r is "AXCheckBox" or r is "AXDisclosureTriangle" then
					set ids to ids & " " & (value of attribute "AXIdentifier" of el) & "=" & (value of el)
				end if
			end repeat
			return ids
		end tell
	end tell
end readList

on closePanel()
	if panelIsOpen() then pressControlCenter()
end closePanel

on run argv
	set cmd to item 1 of argv
	set out to "échec : le panneau s'est refermé à chaque essai"
	repeat with attempt from 1 to 4
		try
			if cmd is "sound" then
				-- Choisit la sortie son : osascript mirror.applescript sound "<nom du périphérique>"
				if openModule("controlcenter-airplay", "sound") then
					set wanted to "sound-device-" & (item 2 of argv)
					set pressed to false
					tell application "System Events"
						tell process "ControlCenter"
							repeat with cb in (every checkbox of scroll area 1 of group 1 of window 1)
								if (value of attribute "AXIdentifier" of cb) is wanted then
									perform action "AXPress" of cb
									set pressed to true
									exit repeat
								end if
							end repeat
						end tell
					end tell
					if pressed then
						set out to "sortie son choisie : " & (item 2 of argv)
						delay 0.6
						exit repeat
					else
						set out to "sortie son introuvable : " & (item 2 of argv)
					end if
				end if
			else if openModule("controlcenter-screen-mirroring", "mirroring") then
				if cmd is "list" then
					set out to readList()
					exit repeat
				else if cmd is "dump" then
					set out to ""
					tell application "System Events"
						tell process "ControlCenter"
							repeat with el in (entire contents of window 1)
								set line_ to (class of el as string)
								try
									set line_ to line_ & " id=" & (value of attribute "AXIdentifier" of el)
								end try
								try
									set line_ to line_ & " desc=" & (description of el)
								end try
								try
									set line_ to line_ & " title=" & (title of el)
								end try
								try
									set line_ to line_ & " value=" & (value of el)
								end try
								set out to out & line_ & linefeed
							end repeat
						end tell
					end tell
					exit repeat
				else if cmd is "toggle" then
					set wanted to "screen-mirroring-device-AirPlay:" & (item 2 of argv)
					set pressed to false
					tell application "System Events"
						tell process "ControlCenter"
							repeat with cb in (UI elements of group 1 of scroll area 1 of group 1 of window 1)
								set r to role of cb
								if (r is "AXCheckBox" or r is "AXDisclosureTriangle") and (value of attribute "AXIdentifier" of cb) is wanted then
									set previousState to value of cb
									perform action "AXPress" of cb
									set pressed to true
									exit repeat
								end if
							end repeat
						end tell
					end tell
					if pressed then
						set out to "cliqué (état avant : " & previousState & ", essai " & attempt & ")"
						delay 0.6
						exit repeat
					else
						set out to "introuvable dans la liste :" & readList()
					end if
				end if
			end if
		end try
		delay 0.7
	end repeat
	closePanel()
	return out
end run
