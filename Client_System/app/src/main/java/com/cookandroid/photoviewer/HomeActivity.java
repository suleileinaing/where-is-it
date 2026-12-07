package com.cookandroid.photoviewer;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.AutoCompleteTextView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

public class HomeActivity extends AppCompatActivity {
    private AutoCompleteTextView input;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_home);
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.homeMain), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        input = findViewById(R.id.homeObjectSearch);
        ObjectClasses.bind(input, findViewById(R.id.showAllObjects));
        ChipGroup quick = findViewById(R.id.quickTargets);
        for (String target : new String[]{"cell phone", "bottle", "book", "remote", "umbrella"}) {
            addTargetChip(quick, target);
        }
        findViewById(R.id.clearRecentSearches).setOnClickListener(v -> {
            getPreferences(MODE_PRIVATE).edit().remove("recent_classes").apply();
            showRecentSearches();
        });
        findViewById(R.id.homeCamera).setOnClickListener(v -> {
            String target = ObjectClasses.read(input);
            if (target == null) return;
            rememberSearch(target);
            startActivity(new Intent(this, CameraSearchActivity.class).putExtra("target_class", target));
        });
        findViewById(R.id.homeRoom).setOnClickListener(v -> {
            String target = ObjectClasses.read(input);
            if (target == null) return;
            rememberSearch(target);
            startActivity(new Intent(this, RoomSearchActivity.class)
                    .putExtra("target_class", target));
        });
        findViewById(R.id.homeHistory).setOnClickListener(v ->
                startActivity(new Intent(this, MainActivity.class)));
    }

    private void addTargetChip(ChipGroup group, String target) {
        Chip chip = new Chip(this);
        chip.setText(ObjectClasses.label(this, target));
        chip.setCheckable(false);
        chip.setEnsureMinTouchTargetSize(true);
        chip.setOnClickListener(v -> {
            String label = ObjectClasses.label(this, target);
            input.setText(label.equals(target) ? target : label + " (" + target + ")", false);
            input.setError(null);
            input.dismissDropDown();
        });
        group.addView(chip);
    }

    private void rememberSearch(String target) {
        List<String> recent = recentSearches();
        recent.remove(target);
        recent.add(0, target);
        if (recent.size() > 5) recent = recent.subList(0, 5);
        getPreferences(MODE_PRIVATE).edit()
                .putString("recent_classes", android.text.TextUtils.join(",", recent)).apply();
    }

    private List<String> recentSearches() {
        String saved = getPreferences(MODE_PRIVATE).getString("recent_classes", "");
        return saved.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(saved.split(",")));
    }

    private void showRecentSearches() {
        List<String> recent = recentSearches();
        findViewById(R.id.recentSearchesSection).setVisibility(recent.isEmpty() ? View.GONE : View.VISIBLE);
        ChipGroup group = findViewById(R.id.recentTargets);
        group.removeAllViews();
        for (String target : recent) addTargetChip(group, target);
    }

    @Override
    protected void onResume() {
        super.onResume();
        showRecentSearches();
    }
}
