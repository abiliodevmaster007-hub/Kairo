package dev.kairo.renderer.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import dev.kairo.components.input.SelectOption;
import dev.kairo.core.KairoId;
import dev.kairo.events.CommonEvents;
import dev.kairo.events.UIEvent;
import dev.kairo.resources.ResourceManager;
import dev.kairo.state.TwoWayLoopGuard;

import android.os.Build;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Instantiates native Android widgets for Kairo v1 components and applies component-level properties.
 * Isolated inside kairo-renderer-android.
 */
public final class KairoViewFactory {
    private static final class SpinnerThemeStyle {
        int textArgb = 0xFFF4F4F5;
        int dropdownBgArgb = 0xFF18181B;
        float fontSizeSp = 15.0f;
    }

    private static final Method SET_STATE_LIST_ANIMATOR_METHOD;

    static {
        Method stateListMethod = null;
        if (Build.VERSION.SDK_INT >= 21) {
            try {
                Class<?> slaClass = Class.forName("android.animation.StateListAnimator");
                stateListMethod = View.class.getMethod("setStateListAnimator", slaClass);
            } catch (Throwable ignored) {
                stateListMethod = null;
            }
        }
        SET_STATE_LIST_ANIMATOR_METHOD = stateListMethod;
    }

    private final Context context;
    private final KairoImeBridge imeBridge;
    private final ResourceManager resourceManager;
    private final TwoWayLoopGuard controlGuard = new TwoWayLoopGuard();
    private final Map<KairoId, List<SelectOption>> selectOptionsByNode = new LinkedHashMap<>();
    private final Map<KairoId, String> selectValueByNode = new LinkedHashMap<>();
    private final Map<KairoId, SpinnerThemeStyle> spinnerStylesByNode = new LinkedHashMap<>();
    private final Map<KairoId, double[]> progressValuesByNode = new LinkedHashMap<>();
    private final Map<KairoId, String> hintByNode = new LinkedHashMap<>();
    private final Map<KairoId, String> placeholderByNode = new LinkedHashMap<>();
    private final Map<String, Bitmap> bitmapCache = new LinkedHashMap<>();

    public KairoViewFactory(Context context, KairoImeBridge imeBridge, ResourceManager resourceManager) {
        this.context = context;
        this.imeBridge = imeBridge;
        this.resourceManager = resourceManager;
    }

    public View createView(KairoId id, String componentType, Consumer<UIEvent> eventSink) {
        return switch (componentType) {
            case "Screen", "Fragment", "Slot", "Column", "Row", "Stack", "Form", "FormField", "Routes" ->
                    new KairoLayoutHostGroup(context);
            case "Box", "Card" -> {
                KairoLayoutHostGroup group = new KairoLayoutHostGroup(context);
                group.setOnClickListener(v -> eventSink.accept(new CommonEvents.ClickEvent(id)));
                yield group;
            }
            case "Scroll", "List" -> {
                KairoLayoutHostGroup.KairoScrollView scroll = new KairoLayoutHostGroup.KairoScrollView(context);
                scroll.setScrollListener((x, y) -> eventSink.accept(new CommonEvents.ScrollEvent(id, x, y)));
                yield scroll;
            }
            case "Text" -> new TextView(context);
            case "DrawerBadge" -> {
                TextView badge = new TextView(context);
                badge.setGravity(android.view.Gravity.CENTER);
                badge.setIncludeFontPadding(false);
                yield badge;
            }
            case "Button" -> {
                Button btn = new Button(context);
                configureButtonBase(btn);
                btn.setOnClickListener(v -> eventSink.accept(new CommonEvents.ClickEvent(id)));
                btn.setOnTouchListener((v, motion) -> {
                    int action = motion.getActionMasked();
                    if (action == MotionEvent.ACTION_DOWN) {
                        eventSink.accept(new CommonEvents.PointerPressEvent(id, true));
                    } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        eventSink.accept(new CommonEvents.PointerPressEvent(id, false));
                    }
                    return false;
                });
                yield btn;
            }
            case "Input" -> {
                EditText et = new EditText(context);
                imeBridge.attachEditTextListeners(id, et, false, eventSink);
                yield et;
            }
            case "TextArea" -> {
                EditText et = new EditText(context);
                imeBridge.attachEditTextListeners(id, et, true, eventSink);
                yield et;
            }
            case "Checkbox" -> {
                CheckBox cb = new CheckBox(context);
                cb.setOnCheckedChangeListener((btn, isChecked) ->
                        controlGuard.runFromView(() -> eventSink.accept(
                                new CommonEvents.ChangeEvent<>(id, !isChecked, isChecked)
                        ))
                );
                cb.setOnFocusChangeListener((v, focused) ->
                        eventSink.accept(new CommonEvents.FocusEvent(id, focused)));
                yield cb;
            }
            case "Switch" -> {
                Switch sw = new Switch(context);
                sw.setOnCheckedChangeListener((btn, isChecked) ->
                        controlGuard.runFromView(() -> eventSink.accept(
                                new CommonEvents.ChangeEvent<>(id, !isChecked, isChecked)
                        ))
                );
                sw.setOnFocusChangeListener((v, focused) ->
                        eventSink.accept(new CommonEvents.FocusEvent(id, focused)));
                yield sw;
            }
            case "Select" -> {
                Spinner spinner = new Spinner(context);
                spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(AdapterView<?> parent, View view, int position, long rowId) {
                        List<SelectOption> opts = selectOptionsByNode.get(id);
                        if (opts == null || position < 0 || position >= opts.size()) return;
                        SelectOption chosen = opts.get(position);
                        if (chosen.disabled()) return;
                        String currentSelected = selectValueByNode.get(id);
                        if (Objects.equals(chosen.value(), currentSelected)) {
                            return;
                        }
                        selectValueByNode.put(id, chosen.value());
                        controlGuard.runFromView(() -> eventSink.accept(
                                new CommonEvents.ChangeEvent<>(id, currentSelected, chosen.value())
                        ));
                    }

                    @Override
                    public void onNothingSelected(AdapterView<?> parent) {}
                });
                yield spinner;
            }
            case "Image", "TopBarLogo" -> {
                ImageView iv = new ImageView(context);
                iv.setScaleType("TopBarLogo".equals(componentType)
                        ? ImageView.ScaleType.FIT_CENTER
                        : ImageView.ScaleType.CENTER_CROP);
                yield iv;
            }
            case "Divider", "DrawerDivider" -> new View(context);
            case "Progress" -> new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
            default -> new FrameLayout(context);
        };
    }

    private final Map<String, View> measureViewCache = new LinkedHashMap<>();
    private final ViewRecyclingPool recyclingPool = new ViewRecyclingPool(64);

    public static final class ViewRecyclingPool {
        private final Map<String, java.util.Queue<View>> pools = new LinkedHashMap<>();
        private final int maxPoolSize;

        public ViewRecyclingPool(int maxPoolSize) {
            this.maxPoolSize = maxPoolSize;
        }

        public View acquire(String type, android.content.Context context, KairoViewFactory factory) {
            java.util.Queue<View> queue = pools.get(type != null ? type : "View");
            if (queue != null && !queue.isEmpty()) {
                View v = queue.poll();
                if (v != null) return v;
            }
            return factory.createMeasureView(type);
        }

        public void recycle(String type, View view) {
            if (view == null) return;
            String key = type != null ? type : "View";
            java.util.Queue<View> queue = pools.computeIfAbsent(key, k -> new java.util.ArrayDeque<>());
            if (queue.size() < maxPoolSize) {
                queue.offer(view);
            }
        }

        public int poolSize(String type) {
            java.util.Queue<View> q = pools.get(type);
            return q != null ? q.size() : 0;
        }
    }

    public ViewRecyclingPool getRecyclingPool() {
        return recyclingPool;
    }

    /**
     * Lightweight unattached widget instance used exclusively during LayoutEngine leaf measurement.
     * Avoids registering IME watchers, click/touch listeners, or Spinner selection callbacks.
     */
    public View createMeasureView(String componentType) {
        String type = componentType != null ? componentType : "View";
        return measureViewCache.computeIfAbsent(type, t -> switch (t) {
            case "Text" -> new TextView(context);
            case "DrawerBadge" -> {
                TextView badge = new TextView(context);
                badge.setGravity(android.view.Gravity.CENTER);
                badge.setIncludeFontPadding(false);
                yield badge;
            }
            case "Button" -> {
                Button btn = new Button(context);
                configureButtonBase(btn);
                yield btn;
            }
            case "Input" -> {
                EditText et = new EditText(context);
                et.setSingleLine(true);
                et.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.LEFT);
                yield et;
            }
            case "TextArea" -> {
                EditText et = new EditText(context);
                et.setSingleLine(false);
                et.setGravity(android.view.Gravity.TOP | android.view.Gravity.LEFT);
                yield et;
            }
            case "Checkbox" -> new CheckBox(context);
            case "Switch" -> new Switch(context);
            case "Select" -> new Spinner(context);
            case "Image", "TopBarLogo" -> {
                ImageView iv = new ImageView(context);
                iv.setScaleType("TopBarLogo".equals(t)
                        ? ImageView.ScaleType.FIT_CENTER
                        : ImageView.ScaleType.CENTER_CROP);
                yield iv;
            }
            case "Divider", "DrawerDivider" -> new View(context);
            case "Progress" -> new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
            default -> new View(context);
        });
    }

    private static void configureButtonBase(Button btn) {
        btn.setTransformationMethod(null);
        btn.setMinWidth(0);
        btn.setMinimumWidth(0);
        btn.setMinHeight(0);
        btn.setMinimumHeight(0);
        btn.setIncludeFontPadding(false);
        btn.setGravity(android.view.Gravity.CENTER);
        if (SET_STATE_LIST_ANIMATOR_METHOD != null) {
            try {
                SET_STATE_LIST_ANIMATOR_METHOD.invoke(btn, new Object[]{ null });
            } catch (Throwable ignored) {}
        }
    }

    public void applyProperty(KairoId id, View view, String componentType, String property, String value) {
        if (view == null || property == null) return;
        String safeVal = value == null ? "" : value;

        KairoAccessibilityBridge.applyProperty(view, property, value);

        if ("text".equals(property) || "value".equals(property)) {
            if (view instanceof EditText et) {
                imeBridge.applyModelText(et, safeVal);
            } else if (view instanceof Spinner sp && "value".equals(property)) {
                applySelectedOption(id, sp, safeVal);
            } else if (view instanceof ProgressBar pb && "value".equals(property)) {
                try {
                    double[] state = progressValuesByNode.computeIfAbsent(id, ignored -> new double[] { 0.0, 1.0 });
                    state[0] = Double.parseDouble(safeVal);
                    applyProgressScaled(pb, state);
                } catch (NumberFormatException ignored) {}
            } else if (view instanceof TextView tv) {
                tv.setText(safeVal);
            }
        } else if ("label".equals(property) && view instanceof CompoundButton cb) {
            cb.setText(safeVal);
        } else if ("placeholder".equals(property) || "hint".equals(property)) {
            if ("hint".equals(property)) {
                if (safeVal.isEmpty()) hintByNode.remove(id);
                else hintByNode.put(id, safeVal);
            } else {
                if (safeVal.isEmpty()) placeholderByNode.remove(id);
                else placeholderByNode.put(id, safeVal);
            }
            if (view instanceof EditText et) {
                String explicitHint = hintByNode.get(id);
                String explicitPlaceholder = placeholderByNode.get(id);
                String effective = (explicitHint != null && !explicitHint.isEmpty())
                        ? explicitHint
                        : (explicitPlaceholder != null ? explicitPlaceholder : "");
                et.setHint(effective);
            }
        } else if ("type".equals(property) && view instanceof EditText et) {
            imeBridge.applyInputType(et, safeVal);
        } else if ("maxLength".equals(property) && view instanceof EditText et) {
            imeBridge.applyMaxLength(et, value);
        } else if ("rows".equals(property) && view instanceof EditText et) {
            try {
                int rows = Integer.parseInt(safeVal.trim());
                if (rows > 0) et.setMinLines(rows);
            } catch (NumberFormatException ignored) {}
        } else if ("checked".equals(property) && view instanceof CompoundButton cb) {
            boolean checked = "true".equalsIgnoreCase(safeVal);
            controlGuard.runFromModel(() -> {
                if (cb.isChecked() != checked) {
                    cb.setChecked(checked);
                }
            });
        } else if ("options".equals(property) && view instanceof Spinner sp) {
            applySelectOptions(id, sp, safeVal);
        } else if ("src".equals(property) && view instanceof ImageView iv) {
            applyLocalImage(iv, safeVal);
        } else if (("fit".equals(property) || "scaleType".equals(property)) && view instanceof ImageView iv) {
            if ("contain".equalsIgnoreCase(safeVal) || "fit".equalsIgnoreCase(safeVal)) {
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            } else {
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            }
        } else if ("max".equals(property) && view instanceof ProgressBar pb) {
            try {
                double[] state = progressValuesByNode.computeIfAbsent(id, ignored -> new double[] { 0.0, 1.0 });
                state[1] = Math.max(0.001, Double.parseDouble(safeVal));
                applyProgressScaled(pb, state);
            } catch (NumberFormatException ignored) {}
        } else if ("indeterminate".equals(property) && view instanceof ProgressBar pb) {
            pb.setIndeterminate("true".equalsIgnoreCase(safeVal));
        } else if ("disabled".equals(property)) {
            view.setEnabled(!"true".equalsIgnoreCase(safeVal));
        } else if ("enabled".equals(property)) {
            view.setEnabled(!"false".equalsIgnoreCase(safeVal));
        } else if ("visible".equals(property)) {
            view.setVisibility("false".equalsIgnoreCase(safeVal) ? View.GONE : View.VISIBLE);
        }
    }

    private static void applyProgressScaled(ProgressBar pb, double[] state) {
        double max = Math.max(0.001, state[1]);
        int scaledMax = Math.max(1, (int) Math.round(max * 1000.0));
        int scaledProgress = Math.max(0, Math.min(scaledMax, (int) Math.round(state[0] * 1000.0)));
        pb.setMax(scaledMax);
        pb.setProgress(scaledProgress);
    }

    public void applyNodeVisualStyle(KairoId id, View view, KairoSceneEncoder.EncodedVisualNode encoded) {
        if (id == null || encoded == null) return;
        if (view instanceof Spinner sp) {
            SpinnerThemeStyle st = spinnerStylesByNode.computeIfAbsent(id, ignored -> new SpinnerThemeStyle());
            st.textArgb = encoded.textArgb();
            st.dropdownBgArgb = KairoColorParser.hasVisibleAlpha(encoded.backgroundArgb())
                    ? encoded.backgroundArgb()
                    : 0xFF18181B;
            if (encoded.fontSizePx() > 0.0f) {
                st.fontSizeSp = encoded.fontSizePx();
            }
            if (sp.getAdapter() instanceof ArrayAdapter<?> adapter) {
                adapter.notifyDataSetChanged();
            }
        }
    }

    public void cleanupNode(KairoId id) {
        selectOptionsByNode.remove(id);
        selectValueByNode.remove(id);
        spinnerStylesByNode.remove(id);
        progressValuesByNode.remove(id);
        hintByNode.remove(id);
        placeholderByNode.remove(id);
    }

    private void applySelectOptions(KairoId id, Spinner spinner, String serialized) {
        List<SelectOption> options = SelectOption.parse(serialized);
        selectOptionsByNode.put(id, options);
        List<String> labels = new ArrayList<>(options.size());
        for (SelectOption opt : options) {
            labels.add(opt.label());
        }
        SpinnerThemeStyle themeStyle = spinnerStylesByNode.computeIfAbsent(id, ignored -> new SpinnerThemeStyle());
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                context,
                android.R.layout.simple_spinner_item,
                labels
        ) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View row = super.getView(position, convertView, parent);
                if (row instanceof TextView tv) {
                    tv.setTextColor(themeStyle.textArgb);
                    tv.setTextSize(themeStyle.fontSizeSp);
                    tv.setPadding(24, 18, 24, 18);
                }
                return row;
            }

            @Override
            public View getDropDownView(int position, View convertView, ViewGroup parent) {
                View row = super.getDropDownView(position, convertView, parent);
                row.setBackgroundColor(themeStyle.dropdownBgArgb);
                if (row instanceof TextView tv) {
                    tv.setTextColor(themeStyle.textArgb);
                    tv.setTextSize(themeStyle.fontSizeSp);
                    tv.setPadding(32, 24, 32, 24);
                }
                return row;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        String pendingValue = selectValueByNode.get(id);
        if ((pendingValue == null || pendingValue.isEmpty()) && !options.isEmpty()) {
            selectValueByNode.put(id, options.get(0).value());
        }
        controlGuard.runFromModel(() -> {
            spinner.setAdapter(adapter);
            if (pendingValue != null && !pendingValue.isEmpty()) {
                for (int i = 0; i < options.size(); i++) {
                    if (options.get(i).value().equals(pendingValue)) {
                        spinner.setSelection(i, false);
                        break;
                    }
                }
            }
        });
    }

    private void applySelectedOption(KairoId id, Spinner spinner, String selectedValue) {
        if (selectedValue != null && !selectedValue.isEmpty()) {
            selectValueByNode.put(id, selectedValue);
        }
        List<SelectOption> options = selectOptionsByNode.get(id);
        if (options == null) return;
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).value().equals(selectedValue)) {
                final int index = i;
                controlGuard.runFromModel(() -> {
                    if (spinner.getSelectedItemPosition() != index) {
                        spinner.setSelection(index, false);
                    }
                });
                return;
            }
        }
    }

    private void applyLocalImage(ImageView imageView, String rawPath) {
        if (resourceManager == null || rawPath.isBlank()) {
            return;
        }
        Bitmap cached = bitmapCache.get(rawPath);
        if (cached != null) {
            imageView.setImageBitmap(cached);
            return;
        }
        try {
            Optional<ResourceManager.LocalResource> resOpt = resourceManager.resolve(rawPath);
            if (resOpt.isPresent()) {
                byte[] bytes = resOpt.get().copyBytes();
                Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                if (bmp != null) {
                    bitmapCache.put(rawPath, bmp);
                    imageView.setImageBitmap(bmp);
                }
            }
        } catch (RuntimeException ignored) {
            // Forbidden or missing local assets fail cleanly without crashing the UI frame
        }
    }
}
