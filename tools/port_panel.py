"""Adapt pinned Apache-2.0 SystemUI sources. No downloaded code is run."""
import re
import subprocess
import tempfile
import hashlib
import sys
import zipfile
from pathlib import Path
from xml.etree import ElementTree as ET

base = Path(__file__).resolve().parents[1]
source = base / 'upstream/android17-release/packages/SystemUI'
edge = source / 'src/com/android/systemui/navigationbar/gestural'
dest = base / 'bridge/src/panel/kotlin/dev/local/nativeback/panel'
check = sys.argv[1:] == ['--check']
staging = tempfile.TemporaryDirectory(prefix='nativeback-panel-')
output = Path(staging.name)
dimens = {e.attrib['name']:e.text.strip() for e in ET.parse(source/'res/values/dimens.xml').getroot()
          if e.get('name','').startswith('navigation_edge_') and e.text}
def dimen(m):
    value = dimens[m[1]]
    while value.startswith('@dimen/'):
        value = dimens[value.split('/')[1]]
    return str(float(value.removesuffix('dp'))) + 'f'
def write(name, s):
    notice = ('// Modified for NativeBack. Android 17 SystemUI code, Apache-2.0.\n'
              '// Independent package, platform resources, lifecycle and gesture callback adapter.\n')
    s = s.replace('com.android.systemui.navigationbar.gestural','dev.local.nativeback.panel')
    s = re.sub(r'(?m)^import (?:com\.android\.(?:systemui|internal)|dagger|androidx\.core|androidx\.annotation|android\.util\.MathUtils)[^\n]*\n','',s)
    (output/name).write_text(notice + s, encoding='utf8')

s=(edge/'EdgePanelParams.kt').read_text()
s=s.replace('import android.util.TypedValue', 'import android.view.animation.Interpolator\nimport android.view.animation.PathInterpolator')
s=s[:s.index('    private fun getDimen(')] + '''    // dp and float values resolved at port time from the matching AOSP XML.
    private fun getDimen(dp: Float) = resources.displayMetrics.density * dp
    private fun getDimenFloat(value: Float) = value
    private fun getPx(dp: Float) = (getDimen(dp) + .5f).toInt()

''' + s[s.index('    fun update(resources:'):]
s = re.sub(r'R\.dimen\.(navigation_edge_\w+)', dimen, s)
assert 'R.dimen.' not in s
write('EdgePanelParams.kt',s)

s=(edge/'BackPanel.kt').read_text()
s=s.replace('import android.util.MathUtils.min', 'import kotlin.math.min')
s=s.replace(', private val latencyTracker: LatencyTracker','')
s=re.sub(r'(?m)^ *latencyTracker\.onAction.*\n','',s)
s=s.replace('com.android.internal.R.color.materialColorOnSecondaryContainer','android.R.color.system_on_secondary_container_dark')
s=s.replace('com.android.internal.R.color.materialColorSecondaryContainer','android.R.color.system_secondary_container_dark')
s=s.replace('com.android.internal.R.color.materialColorOnSecondaryFixed','android.R.color.system_on_secondary_fixed')
s=s.replace('com.android.internal.R.color.materialColorSecondaryFixedDim','android.R.color.system_secondary_fixed_dim')
s=s.replace('    override fun onDraw(canvas: Canvas) {','    var drawnFrames = 0\n    override fun onDraw(canvas: Canvas) {\n        drawnFrames++')
write('BackPanel.kt',s)

s=(edge/'BackPanelController.kt').read_text()
s=s[:s.index('class BackPanelController\n@AssistedInject')] + '''class BackPanelController(
    context: Context,
    private val windowManager: WindowManager,
    private val mainHandler: Handler,
) {
    private val mView = BackPanel(context)
    private val resources get() = mView.resources
    private val viewConfiguration = ViewConfiguration.get(context)
    interface BackCallback {
        fun setTriggerBack(trigger: Boolean)
        fun triggerBack()
        fun cancelBack()
    }
    fun frameCount() = mView.drawnFrames
    fun positionBeforeShow() {
        if (mView.isAttachedToWindow) windowManager.updateViewLayout(mView, layoutParams)
    }
    fun phase(): String = currentState.name
    fun refresh() {
        updateConfiguration()
        updateArrowDirection(resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL)
    }
    private fun Handler.postDelayed(delay: Long, block: () -> Unit) {
        postDelayed(Runnable { block() }, delay)
    }

''' + s[s.index('    @VisibleForTesting internal var params:'):]
s = s[:s.index('    private val configurationListener =')] + '''    fun prepare() {
        refresh()
        updateArrowState(GestureState.GONE, force = true)
        updateRestingArrowDimens()
    }
    private fun updateArrowDirection(isLayoutRtl: Boolean) {
        mView.arrowsPointLeft = isLayoutRtl
    }

''' + s[s.index('    override fun onMotionEvent'):]
s=s[:s.index('        // First, update the jank tracker')] + s[s.index('        when (currentState) {\n            GestureState.CANCELLED -> {\n                backCallback.cancelBack()'):]
s=s.replace('@VisibleForTesting ','').replace('    @VisibleForTesting\n','').replace('systemClock.uptimeMillis()', 'android.os.SystemClock.uptimeMillis()')
s=s.replace('NavigationEdgeBackPlugin.BackCallback','BackCallback')
s=s.replace('                interactionJankMonitor.cancel(Cuj.CUJ_BACK_PANEL_ARROW)\n','')
s=re.sub(r'(?m)^    override fun ','    fun ',s)
s=re.sub(r'vibratorHelper.performHapticFeedback\(\s*mView,\s*(HapticFeedbackConstants\.\w+),\s*\)',r'mView.performHapticFeedback(\1)',s)
s=s.replace('mView.isVisible = false','mView.visibility = android.view.View.GONE').replace('mView.isVisible = true','mView.visibility = android.view.View.VISIBLE')
s=s.replace('        windowManager.removeView(mView)','        mainHandler.removeCallbacksAndMessages(null)\n        mView.cancelAnimations()\n        windowManager.removeView(mView)')
s=s.replace('                cancelAllPendingAnimations()','                mainHandler.removeCallbacksAndMessages(null)\n                cancelAllPendingAnimations()')
s += '''
private object MathUtils {
    fun saturate(f: Float) = f.coerceIn(0f, 1f)
    fun constrain(v: Int, min: Int, max: Int) = v.coerceIn(min, max)
    fun lerp(x: Float, y: Float, p: Float) = x + (y - x) * p
    fun smoothStep(a: Float, b: Float, x: Float) = saturate((x-a)/(b-a))
}
'''
# Re-enter ACTIVE after a reversal held past the AOSP dwell time. A
# stationary pointer may emit no more MOVE events before ACTION_UP.
s=s.replace("    private var entryToActiveDelay = 0F", """    private val resumeAfterHold = Runnable {
        if (currentState == GestureState.INACTIVE && pastThresholdWhileEntryOrInactiveTime != 0L) {
            updateArrowState(GestureState.ACTIVE)
        }
    }
    private fun clearThreshold() {
        mainHandler.removeCallbacks(resumeAfterHold)
        pastThresholdWhileEntryOrInactiveTime = 0L
    }
    private var entryToActiveDelay = 0F""")
s=s.replace("                startY = event.y", """                startY = event.y
                touchDeltaStartX = startX
                previousXTranslation = 0f
                previousXTranslationOnActiveOffset = 0f
                totalTouchDeltaActive = 0f
                totalTouchDeltaInactive = 0f
                clearThreshold()""")
s=s.replace("        previousState = currentState", """        clearThreshold()
        previousState = currentState""")
s=s.replace("            pastThresholdWhileEntryOrInactiveTime = resetValue", "            clearThreshold()")
s=s.replace("            entryToActiveDelay = dynamicDelay()", """            entryToActiveDelay = dynamicDelay()
            if (currentState == GestureState.INACTIVE) {
                mainHandler.postAtTime(
                    resumeAfterHold,
                    pastThresholdWhileEntryOrInactiveTime + entryToActiveDelay.toLong() + 1,
                )
            }""")
s=s.replace("            MotionEvent.ACTION_UP -> {", """            MotionEvent.ACTION_UP -> {
                clearThreshold()""")
# A voluntary reversal must use the same exit spring as an ordinary user
# cancellation. ACTION_CANCEL is reserved for an external interruption.
s=s.replace("    fun onMotionEvent(event: MotionEvent) {", """    fun retractGesture() {
        clearThreshold()
        if (currentState != GestureState.GONE) updateArrowState(GestureState.CANCELLED)
        velocityTracker = null
    }

    fun onMotionEvent(event: MotionEvent) {""")
write('BackPanelController.kt',s)

# Apply the NativeBack appearance and runtime blur adapter to generated code.
subprocess.run(['patch', '-p1', '-s', '-F', '0', '-i', str(base/'tools/panel-style.patch')],
               cwd=output, check=True)
for file in sorted(output.glob('*.kt')):
    result = dest/file.name
    if check:
        if result.read_bytes() != file.read_bytes():
            raise ValueError('Stale panel port ' + str(result))
    else:
        dest.mkdir(parents=True, exist_ok=True)
        result.write_bytes(file.read_bytes())
staging.cleanup()

if not check and len(sys.argv) > 1:
    jar=Path(sys.argv[1])
    assert hashlib.sha256(jar.read_bytes()).hexdigest()=='d730234d4276722a13721feea2630a5aaa189d5dc11681aacc7cfe94527d7b94'
    with zipfile.ZipFile(jar) as z:
        for path in z.namelist():
            if not path.startswith('androidx/dynamicanimation/animation/') or not path.endswith('.java') or path.endswith('FlingAnimation.java'):continue
            out=base/'bridge/src/springs/java'/path
            out.parent.mkdir(parents=True,exist_ok=True)
            s=z.read(path).decode()
            s=re.sub(r'(?m)^import (?:androidx\.annotation|androidx\.core|org\.jspecify)[^\n]*\n','',s)
            s=re.sub(r'@(FloatRange|RestrictTo|RequiresApi)\([^)]*\)\s*','',s)
            s=re.sub(r'@(NonNull|Nullable|MainThread|VisibleForTesting)\s*','',s)
            s=s.replace('androidx.collection.SimpleArrayMap','android.util.ArrayMap').replace('SimpleArrayMap','ArrayMap')
            s=re.sub(r'ViewCompat\.(get\w+)\(view\)',r'view.\1()',s)
            s=re.sub(r'ViewCompat\.(set\w+)\(view, value\)',r'view.\1(value)',s)
            out.write_text('// Modified for NativeBack. Use platform ArrayMap and API 36 View methods, omit support annotations.\n'+s)
