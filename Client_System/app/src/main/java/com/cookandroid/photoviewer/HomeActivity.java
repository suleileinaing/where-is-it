package com.cookandroid.photoviewer;

import android.content.Intent;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

public class HomeActivity extends AppCompatActivity {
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
        AutoCompleteTextView input = findViewById(R.id.homeObjectSearch);
        input.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line,
                getResources().getStringArray(R.array.object_classes)));
        input.setOnClickListener(v -> input.showDropDown());
        findViewById(R.id.homeCamera).setOnClickListener(v -> {
            String target = ObjectClasses.read(input);
            if (target == null) return;
            startActivity(new Intent(this, CameraSearchActivity.class).putExtra("target_class", target));
        });
        findViewById(R.id.homeRoom).setOnClickListener(v -> {
            String target = ObjectClasses.read(input);
            if (target == null) return;
            startActivity(new Intent(this, RoomSearchActivity.class)
                    .putExtra("target_class", target));
        });
        findViewById(R.id.homeHistory).setOnClickListener(v ->
                startActivity(new Intent(this, MainActivity.class)));
    }
}
