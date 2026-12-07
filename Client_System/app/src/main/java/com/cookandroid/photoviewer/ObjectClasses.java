package com.cookandroid.photoviewer;

import android.content.Context;
import android.widget.AutoCompleteTextView;
import android.widget.ArrayAdapter;
import android.widget.CompoundButton;

final class ObjectClasses {
    private ObjectClasses() { }

    static void bind(AutoCompleteTextView input, CompoundButton showAll) {
        showAll.setOnCheckedChangeListener((button, checked) -> setChoices(input, checked));
        setChoices(input, showAll.isChecked());
        input.setOnClickListener(v -> input.showDropDown());
    }

    private static void setChoices(AutoCompleteTextView input, boolean showAll) {
        int choices = showAll ? R.array.object_classes : R.array.common_object_classes;
        input.setAdapter(new ArrayAdapter<>(input.getContext(),
                android.R.layout.simple_dropdown_item_1line,
                input.getResources().getStringArray(choices)));
    }

    static String label(Context context, String target) {
        for (String item : context.getResources().getStringArray(R.array.common_object_classes)) {
            if (normalizeClass(item).equals(target)) {
                int open = item.lastIndexOf('(');
                return open >= 0 ? item.substring(0, open).trim() : item;
            }
        }
        return target;
    }

    static String read(AutoCompleteTextView input) {
        String value = normalizeClass(input.getText().toString());
        for (int choices : new int[]{R.array.common_object_classes, R.array.object_classes}) {
            for (String item : input.getResources().getStringArray(choices)) {
                String english = normalizeClass(item);
                int open = item.lastIndexOf('(');
                String label = open >= 0 ? item.substring(0, open).trim() : item;
                if (english.equals(value) || label.equals(value)) {
                    input.setError(null);
                    return english;
                }
            }
        }
        input.setError("지원하는 물건을 선택하거나 입력해 주세요.");
        return null;
    }

    private static String normalizeClass(String value) {
        value = value.trim().toLowerCase(java.util.Locale.ROOT);
        int open = value.lastIndexOf('(');
        if (open >= 0 && value.endsWith(")")) value = value.substring(open + 1, value.length() - 1);
        switch (value) {
            case "병": return "bottle";
            case "휴대폰": case "핸드폰": case "phone": return "cell phone";
            case "노트북": return "laptop";
            case "컵": return "cup";
            case "책": return "book";
            case "꽃병": return "vase";
            default: return value;
        }
    }

}
