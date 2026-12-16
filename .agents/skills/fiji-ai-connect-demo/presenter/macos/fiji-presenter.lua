require("hs.ipc")

local M = {}

M.VERSION = "1.0.0"
M._captionCanvas = nil
M._pointerCanvas = nil
M._pointerTimer = nil
M._flashTimer = nil
M._hotkey = nil

local CAPTION_RESERVE = 64
local CALLOUT_AND_IMAGE_RESERVE = 345

local function primaryFrame()
  local screen = hs.screen.primaryScreen()
  if not screen then
    return { x = 0, y = 33, w = 1728, h = 1007 }
  end
  return screen:frame()
end

local function resolveStageWidth(sf, requestedWidth, clientWin, arrangeClient)
  if type(requestedWidth) == "number" and requestedWidth >= 400 then
    return math.min(math.floor(requestedWidth), math.floor(sf.w)), "explicit"
  end
  if not arrangeClient and clientWin then
    local cf = clientWin:frame()
    local minRightColumnX = sf.x + math.floor(sf.w * 0.45)
    local maxRightColumnX = sf.x + sf.w - 220
    if cf.x >= minRightColumnX and cf.x <= maxRightColumnX then
      return math.floor(cf.x - sf.x), "client_left_edge"
    end
  end
  return math.floor(sf.w * 0.65), "default_65_percent"
end

local function findFijiApp(pid)
  if type(pid) == "number" and pid > 0 then
    local app = hs.application.applicationForPID(math.floor(pid))
    if app then
      return app
    end
  end

  local candidates = hs.application.runningApplications()
  for _, app in ipairs(candidates) do
    local name = app:name() or ""
    if name == "Fiji" or name:match("^fiji%-macos") or name == "ImageJ" then
      return app
    end
  end

  -- Query WindowServer once instead of calling app:allWindows() on every daemon.
  for _, win in ipairs(hs.window.orderedWindows()) do
    local title = win:title() or ""
    if title == "(Fiji Is Just) ImageJ" or title == "Fiji Chat" or title == "Fiji Chat..." then
      local app = win:application()
      if app then
        return app
      end
    end
  end

  return nil
end

local function findTeacherClientWindow(fijiPid)
  for _, win in ipairs(hs.window.orderedWindows()) do
    if win:isVisible() and win:isStandard() then
      local app = win:application()
      if app and app:pid() ~= fijiPid and app:name() ~= "Hammerspoon" then
        return win, app
      end
    end
  end
  return nil, nil
end

local function framesIntersect(a, b)
  return a.x < (b.x + b.w)
    and (a.x + a.w) > b.x
    and a.y < (b.y + b.h)
    and (a.y + a.h) > b.y
end

local function isFrameInsideStage(cur, sf, stageW)
  return cur.x >= sf.x
    and (cur.x + cur.w) <= (sf.x + stageW)
    and cur.y >= sf.y
    and (cur.y + cur.h) <= (sf.y + sf.h)
end

local function computeStageOcclusions(fijiPid)
  local ordered = hs.window.orderedWindows()
  local fijiEntries = {}
  for z, win in ipairs(ordered) do
    local app = win:application()
    if app and app:pid() == fijiPid and win:isVisible() then
      local wf = win:frame()
      table.insert(fijiEntries, {
        z = z,
        frame = {
          x = math.floor(wf.x),
          y = math.floor(wf.y),
          w = math.floor(wf.w),
          h = math.floor(wf.h),
        },
      })
    end
  end
  if #fijiEntries == 0 then
    return {}
  end

  local occluded = {}
  for z, win in ipairs(ordered) do
    local app = win:application()
    if app and app:pid() ~= fijiPid and app:name() ~= "Hammerspoon" and win:isVisible() then
      local wf = win:frame()
      local rect = {
        x = math.floor(wf.x),
        y = math.floor(wf.y),
        w = math.floor(wf.w),
        h = math.floor(wf.h),
      }
      for _, fijiEntry in ipairs(fijiEntries) do
        if fijiEntry.z > z and framesIntersect(rect, fijiEntry.frame) then
          table.insert(occluded, {
            app = app:name() or "",
            title = win:title() or "",
            z = z,
            frame = rect,
          })
          break
        end
      end
    end
  end
  return occluded
end

-- WindowServer commits application activation asynchronously, so sample briefly
-- until Fiji rises or the 250 ms budget expires.
local function waitForStageOcclusionsToSettle(fijiPid)
  local occluded = computeStageOcclusions(fijiPid)
  for _ = 1, 10 do
    if #occluded == 0 then
      return occluded
    end
    hs.timer.usleep(25000)
    occluded = computeStageOcclusions(fijiPid)
  end
  return occluded
end

local function clampFrameToStage(frame, sf, stageW)
  local maxW = math.max(120, stageW - 16)
  local maxH = math.max(80, sf.h - CAPTION_RESERVE - 8)
  local w = math.min(frame.w, maxW)
  local h = math.min(frame.h, maxH)
  local minX = sf.x + 8
  local maxX = sf.x + stageW - w - 8
  local minY = sf.y + 4
  local maxY = sf.y + sf.h - CAPTION_RESERVE - h - 4
  local x = math.max(minX, math.min(frame.x, maxX))
  local y = math.max(minY, math.min(frame.y, maxY))
  return { x = math.floor(x), y = math.floor(y), w = math.floor(w), h = math.floor(h) }
end

local function isModalOrDialogTitle(title)
  return title == "Fiji Chat..."
    or title == "ImageJ Updater"
    or title == "Manage Update Sites"
    or title == "Manage Fiji MCP Server..."
    or title == "Manage API Keys..."
    or title == "Unlock API Key Vault"
    or title == "Fiji MCP Tools"
end

local function isScriptTitle(title)
  return title:match("%.ijm$")
    or title:match("%.py$")
    or title:match("%.groovy$")
    or title:match("%.js$")
    or title:match("Script Editor")
end

local function isImageTitle(title)
  return title:match("%.gif$")
    or title:match("%.tif$")
    or title:match("%.tiff$")
    or title:match("%.png$")
    or title:match("%.jpg$")
    or title:match("%.jpeg$")
end

local function isInteractiveGuideCallout(title)
  return title == ""
end

local function keepWithinStageRightEdge(cur, sf, stageW)
  if cur.x + cur.w > sf.x + stageW - 8 then
    return {
      x = math.floor(math.max(sf.x + 8, sf.x + stageW - cur.w - 8)),
      y = math.floor(cur.y),
      w = math.floor(cur.w),
      h = math.floor(cur.h),
    }
  end
  return nil
end

local function targetFrameForWindow(title, cur, sf, stageW)
  local usableH = sf.h - CAPTION_RESERVE

  if title == "(Fiji Is Just) ImageJ" then
    return clampFrameToStage({
      x = sf.x + 8,
      y = sf.y + 4,
      w = math.min(cur.w, stageW - 16),
      h = cur.h,
    }, sf, stageW)
  end

  if title == "Fiji Chat" then
    local chatW = math.max(520, math.min(760, stageW - CALLOUT_AND_IMAGE_RESERVE))
    local chatH = math.max(420, math.min(640, usableH - 110))
    return clampFrameToStage({
      x = sf.x + 8,
      y = sf.y + 98,
      w = chatW,
      h = chatH,
    }, sf, stageW)
  end

  if title == "Results" then
    local resultsH = math.min(215, math.max(160, math.floor(usableH * 0.24)))
    return clampFrameToStage({
      x = sf.x + 8,
      y = sf.y + usableH - resultsH - 4,
      w = stageW - 16,
      h = resultsH,
    }, sf, stageW)
  end

  if title == "ROI Manager" then
    local roiW = math.min(math.max(cur.w, 227), 320)
    local roiH = math.min(math.max(cur.h, 250), 290)
    return clampFrameToStage({
      x = sf.x + stageW - roiW - 10,
      y = sf.y + 420,
      w = roiW,
      h = roiH,
    }, sf, stageW)
  end

  if isScriptTitle(title) then
    local edW = math.min(680, math.max(460, stageW - 410))
    local edH = math.min(520, math.max(360, usableH - 250))
    return clampFrameToStage({
      x = sf.x + stageW - edW - 10,
      y = sf.y + 110,
      w = edW,
      h = edH,
    }, sf, stageW)
  end

  if isImageTitle(title) then
    return clampFrameToStage({
      x = sf.x + stageW - cur.w - 14,
      y = sf.y + 104,
      w = cur.w,
      h = cur.h,
    }, sf, stageW)
  end

  if isModalOrDialogTitle(title) then
    return clampFrameToStage({
      x = sf.x + math.floor((stageW - cur.w) / 2),
      y = sf.y + math.floor((usableH - cur.h) / 2),
      w = cur.w,
      h = cur.h,
    }, sf, stageW)
  end

  if isInteractiveGuideCallout(title) then
    return keepWithinStageRightEdge(cur, sf, stageW)
  end

  return clampFrameToStage(cur, sf, stageW)
end

local function clearPointerOverlay()
  if M._pointerTimer then
    M._pointerTimer:stop()
    M._pointerTimer = nil
  end
  if M._flashTimer then
    M._flashTimer:stop()
    M._flashTimer = nil
  end
  if M._pointerCanvas then
    M._pointerCanvas:delete()
    M._pointerCanvas = nil
  end
end

local function easeInOutCubic(t)
  if t < 0.5 then
    return 4 * t * t * t
  end
  local f = -2 * t + 2
  return 1 - (f * f * f) / 2
end

local function buildPointerCanvas(cx, cy, radius, strokeAlpha, fillAlpha)
  local size = radius * 2 + 12
  local canvas = hs.canvas.new({
    x = math.floor(cx - size / 2),
    y = math.floor(cy - size / 2),
    w = size,
    h = size,
  })
  canvas:level(hs.canvas.windowLevels.overlay)
  canvas:behavior(hs.canvas.windowBehaviors.canJoinAllSpaces)
  canvas:clickActivating(false)
  canvas:canvasMouseEvents(false, false, false, false)
  canvas[1] = {
    type = "circle",
    action = "strokeAndFill",
    center = { x = size / 2, y = size / 2 },
    radius = radius,
    strokeColor = { red = 0.08, green = 0.55, blue = 1.0, alpha = strokeAlpha },
    fillColor = { red = 0.15, green = 0.65, blue = 1.0, alpha = fillAlpha },
    strokeWidth = 4,
  }
  canvas:show()
  return canvas
end

function M.status()
  local sf = primaryFrame()
  return {
    ok = true,
    version = M.VERSION,
    accessibility = hs.accessibilityState(),
    screen = { x = sf.x, y = sf.y, w = sf.w, h = sf.h },
    caption_visible = M._captionCanvas ~= nil,
  }
end

function M.stageFiji(opts)
  opts = opts or {}
  if not hs.accessibilityState() then
    return {
      ok = false,
      accessibility = false,
      error = "Hammerspoon lacks macOS Accessibility permission.",
      action = "Open System Settings > Privacy & Security > Accessibility and enable Hammerspoon.",
    }
  end

  local sf = primaryFrame()
  local fijiApp = findFijiApp(opts.pid)
  if not fijiApp then
    local defaultW = math.floor(sf.w * 0.65)
    return {
      ok = false,
      error = "No running Fiji application found.",
      stage = { x = sf.x, y = sf.y, w = defaultW, h = sf.h, source = "default_65_percent" },
    }
  end

  local fijiPid = fijiApp:pid()
  local clientWin, clientApp = findTeacherClientWindow(fijiPid)
  local arrangeClient = opts.arrangeClient == true
  local stageW, stageSource = resolveStageWidth(sf, opts.stageWidth, clientWin, arrangeClient)

  local staged = {}
  local raisedTitle = nil
  local raiseNeedle = type(opts.raiseWindow) == "string" and opts.raiseWindow ~= "" and opts.raiseWindow:lower() or nil
  local winToRaise = nil

  for _, win in ipairs(fijiApp:allWindows()) do
    if win:isVisible() then
      local title = win:title() or ""
      local cur = win:frame()
      local target = targetFrameForWindow(title, cur, sf, stageW)
      if target then
        win:setFrame(target, 0)
        cur = win:frame()
      end
      local frameObj = {
        x = math.floor(cur.x),
        y = math.floor(cur.y),
        w = math.floor(cur.w),
        h = math.floor(cur.h),
      }
      table.insert(staged, {
        title = title,
        frame = frameObj,
        inside_stage = isFrameInsideStage(frameObj, sf, stageW),
      })
      if raiseNeedle and title:lower():find(raiseNeedle, 1, true) then
        winToRaise = win
        raisedTitle = title
      end
    end
  end

  local clientArranged = nil
  if arrangeClient and clientWin and clientApp then
    local cframe = {
      x = math.floor(sf.x + stageW),
      y = math.floor(sf.y),
      w = math.floor(sf.w - stageW),
      h = math.floor(sf.h),
    }
    clientWin:setFrame(cframe, 0)
    clientArranged = { app = clientApp:name(), frame = cframe }
  end

  fijiApp:unhide()
  fijiApp:activate(true)

  if winToRaise then
    winToRaise:raise()
    winToRaise:focus()
  end

  local clientInfo = nil
  if clientWin and clientApp then
    local cf = clientWin:frame()
    local cRect = {
      x = math.floor(cf.x),
      y = math.floor(cf.y),
      w = math.floor(cf.w),
      h = math.floor(cf.h),
    }
    local stageRect = { x = sf.x, y = sf.y, w = stageW, h = sf.h }
    clientInfo = {
      app = clientApp:name() or "",
      title = clientWin:title() or "",
      frame = cRect,
      overlaps_stage = framesIntersect(cRect, stageRect),
    }
  end

  local occludedBy = waitForStageOcclusionsToSettle(fijiPid)

  return {
    ok = true,
    fiji_pid = fijiPid,
    stage = { x = sf.x, y = sf.y, w = stageW, h = sf.h, source = stageSource },
    client = clientInfo,
    windows = staged,
    occluded_by = occludedBy,
    raised = raisedTitle,
    client_arranged = clientArranged,
  }
end

function M.pointTo(opts)
  opts = opts or {}
  if not hs.accessibilityState() then
    return {
      ok = false,
      accessibility = false,
      error = "Hammerspoon lacks macOS Accessibility permission.",
      action = "Open System Settings > Privacy & Security > Accessibility and enable Hammerspoon.",
    }
  end

  local tx = tonumber(opts.x)
  local ty = tonumber(opts.y)
  if not tx or not ty then
    return { ok = false, error = "x and y coordinates are required numbers." }
  end

  local durationMs = math.max(150, math.min(2000, math.floor(tonumber(opts.durationMs) or 350)))
  local flash = opts.flash ~= false

  clearPointerOverlay()

  local startPos = hs.mouse.absolutePosition()
  local steps = math.max(8, math.floor(durationMs / 16))
  local stepIndex = 0
  local ringRadius = 22
  M._pointerCanvas = buildPointerCanvas(startPos.x, startPos.y, ringRadius, 0.92, 0.14)

  M._pointerTimer = hs.timer.doEvery(durationMs / (steps * 1000), function()
    stepIndex = stepIndex + 1
    local progress = math.min(1, stepIndex / steps)
    local eased = easeInOutCubic(progress)
    local cx = startPos.x + (tx - startPos.x) * eased
    local cy = startPos.y + (ty - startPos.y) * eased
    hs.mouse.absolutePosition({ x = cx, y = cy })
    if M._pointerCanvas then
      local size = ringRadius * 2 + 12
      M._pointerCanvas:topLeft({ x = math.floor(cx - size / 2), y = math.floor(cy - size / 2) })
    end

    if progress >= 1 then
      if M._pointerTimer then
        M._pointerTimer:stop()
        M._pointerTimer = nil
      end
      if flash then
        if M._pointerCanvas then
          M._pointerCanvas:delete()
          M._pointerCanvas = nil
        end
        local pulseFrame = 0
        local pulseSteps = 10
        M._pointerCanvas = buildPointerCanvas(tx, ty, 18, 0.98, 0.30)
        M._flashTimer = hs.timer.doEvery(0.032, function()
          pulseFrame = pulseFrame + 1
          local p = pulseFrame / pulseSteps
          if p >= 1 or not M._pointerCanvas then
            clearPointerOverlay()
            return
          end
          local r = 18 + p * 22
          local alpha = 1 - p
          local size = math.ceil(r * 2 + 12)
          M._pointerCanvas:frame({
            x = math.floor(tx - size / 2),
            y = math.floor(ty - size / 2),
            w = size,
            h = size,
          })
          M._pointerCanvas[1].center = { x = size / 2, y = size / 2 }
          M._pointerCanvas[1].radius = r
          M._pointerCanvas[1].strokeColor = { red = 0.08, green = 0.55, blue = 1.0, alpha = alpha }
          M._pointerCanvas[1].fillColor = { red = 0.15, green = 0.65, blue = 1.0, alpha = alpha * 0.25 }
        end)
      else
        M._flashTimer = hs.timer.doAfter(0.45, clearPointerOverlay)
      end
    end
  end)

  return {
    ok = true,
    x = math.floor(tx),
    y = math.floor(ty),
    duration_ms = durationMs,
    flash = flash,
  }
end

function M.setCaption(opts)
  opts = opts or {}
  local rawText = type(opts.text) == "string" and opts.text or ""
  local text = rawText:gsub("^%s+", ""):gsub("%s+$", "")

  if text == "" then
    if M._captionCanvas then
      M._captionCanvas:delete()
      M._captionCanvas = nil
    end
    return { ok = true, visible = false }
  end

  local step = type(opts.step) == "string" and opts.step:gsub("^%s+", ""):gsub("%s+$", "") or ""
  local sf = primaryFrame()
  local fijiApp = findFijiApp(nil)
  local clientWin = findTeacherClientWindow(fijiApp and fijiApp:pid() or -1)
  local stageW = resolveStageWidth(sf, opts.stageWidth, clientWin, false)
  local frame = {
    x = math.floor(sf.x + 16),
    y = math.floor(sf.y + sf.h - 56),
    w = math.floor(stageW - 32),
    h = 46,
  }

  if M._captionCanvas then
    M._captionCanvas:delete()
    M._captionCanvas = nil
  end

  local canvas = hs.canvas.new(frame)
  canvas:level(hs.canvas.windowLevels.floating)
  canvas:behavior(hs.canvas.windowBehaviors.canJoinAllSpaces)
  canvas:clickActivating(false)
  canvas:canvasMouseEvents(false, false, false, false)

  canvas[1] = {
    type = "rectangle",
    action = "strokeAndFill",
    roundedRectRadii = { xRadius = 12, yRadius = 12 },
    fillColor = { red = 0.08, green = 0.10, blue = 0.14, alpha = 0.92 },
    strokeColor = { red = 1, green = 1, blue = 1, alpha = 0.18 },
    strokeWidth = 1.5,
  }

  local textLeft = 18
  local nextIndex = 2
  if step ~= "" then
    local badgeW = math.max(82, math.min(180, #step * 11 + 26))
    canvas[nextIndex] = {
      type = "rectangle",
      action = "fill",
      frame = { x = 10, y = 8, w = badgeW, h = 30 },
      roundedRectRadii = { xRadius = 8, yRadius = 8 },
      fillColor = { red = 0.15, green = 0.39, blue = 0.92, alpha = 1.0 },
    }
    canvas[nextIndex + 1] = {
      type = "text",
      frame = { x = 10, y = 12, w = badgeW, h = 24 },
      text = step,
      textColor = { white = 1, alpha = 1 },
      textFont = ".AppleSystemUIFontBold",
      textSize = 15,
      textAlignment = "center",
    }
    textLeft = 10 + badgeW + 14
    nextIndex = nextIndex + 2
  end

  canvas[nextIndex] = {
    type = "text",
    frame = { x = textLeft, y = 11, w = frame.w - textLeft - 14, h = 28 },
    text = text,
    textColor = { white = 1, alpha = 0.97 },
    textFont = ".AppleSystemUIFont",
    textSize = 18,
    textLineBreak = "truncateTail",
  }

  canvas:show()
  M._captionCanvas = canvas

  return {
    ok = true,
    visible = true,
    step = step ~= "" and step or nil,
    text = text,
    bounds = frame,
  }
end

local function cleanupPresenterState(mod)
  if type(mod) ~= "table" then
    return
  end
  if mod._pointerTimer then
    mod._pointerTimer:stop()
    mod._pointerTimer = nil
  end
  if mod._flashTimer then
    mod._flashTimer:stop()
    mod._flashTimer = nil
  end
  if mod._pointerCanvas then
    mod._pointerCanvas:delete()
    mod._pointerCanvas = nil
  end
  if mod._captionCanvas then
    mod._captionCanvas:delete()
    mod._captionCanvas = nil
  end
  if mod._hotkey then
    mod._hotkey:delete()
    mod._hotkey = nil
  end
end

function M.cleanup()
  cleanupPresenterState(M)
end

function M.bindHotkey()
  if M._hotkey then
    M._hotkey:delete()
  end
  M._hotkey = hs.hotkey.bind({ "cmd", "ctrl", "alt" }, "f", function()
    local res = M.stageFiji({})
    if res.ok then
      hs.alert.show("Fiji demo stage aligned", 1.2)
    else
      hs.alert.show(res.error or "Could not align Fiji stage", 2.0)
    end
  end)
end

function M.dispatch(base64Payload)
  local decoded = hs.base64.decode(base64Payload or "")
  local req = decoded and hs.json.decode(decoded) or nil
  if type(req) ~= "table" or type(req.method) ~= "string" then
    return hs.json.encode({ ok = false, error = "Invalid dispatch payload." })
  end

  local params = type(req.params) == "table" and req.params or {}
  local ok, result = pcall(function()
    if req.method == "stage_fiji" then
      return M.stageFiji(params)
    elseif req.method == "point_to" then
      return M.pointTo(params)
    elseif req.method == "caption" then
      return M.setCaption(params)
    elseif req.method == "status" then
      return M.status()
    else
      return { ok = false, error = "Unknown presenter method: " .. tostring(req.method) }
    end
  end)

  if not ok then
    return hs.json.encode({ ok = false, error = tostring(result) })
  end
  return hs.json.encode(result)
end

cleanupPresenterState(_G.fijiPresenter)
_G.fijiPresenter = M
M.bindHotkey()

return M
