package net.kdt.pojavlaunch.fragments;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.math.MathUtils;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.modloaders.modpacks.ModItemAdapter;
import net.kdt.pojavlaunch.modloaders.modpacks.api.CommonApi;
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModpackApi;
import net.kdt.pojavlaunch.modloaders.modpacks.models.SearchFilters;
import net.kdt.pojavlaunch.profiles.VersionSelectorDialog;
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper;

public class SearchModFragment extends Fragment implements ModItemAdapter.SearchResultCallback {

    public static final String TAG = "SearchModFragment";
    private View mOverlay;
    private float mOverlayTopCache; // Padding cache reduce resource lookup

    private final RecyclerView.OnScrollListener mOverlayPositionListener = new RecyclerView.OnScrollListener() {
        @Override
        public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
            mOverlay.setY(MathUtils.clamp(mOverlay.getY() - dy, -mOverlay.getHeight(), mOverlayTopCache));
        }
    };

    private EditText mSearchEditText;
    private ImageButton mFilterButton;
    private RecyclerView mRecyclerview;
    private ModItemAdapter mModItemAdapter;
    private ProgressBar mSearchProgressBar;
    private TextView mStatusTextView;
    private ColorStateList mDefaultTextColor;

    private ModpackApi modpackApi;

    private final SearchFilters mSearchFilters;
    private String mInstanceMc;
    private String mInstanceLoader;

    public SearchModFragment(){
        super(R.layout.fragment_mod_search);
        mSearchFilters = new SearchFilters();
        mSearchFilters.isModpack = true;
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        modpackApi = new CommonApi(context.getString(R.string.curseforge_api_key));
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        Bundle args = getArguments();
        if (args != null && args.getBoolean("paraguacraft_store", false)) {
            String type = args.getString("type", "mod");
            mSearchFilters.projectType = type;
            mSearchFilters.isModpack = "modpack".equals(type);
            mInstanceMc = args.getString("instance_mc");
            mInstanceLoader = args.getString("instance_loader");
            net.paraguacraft.mobile.StoreInstall.pendingType = mSearchFilters.projectType;
        }
        // You can only access resources after attaching to current context
        mModItemAdapter = new ModItemAdapter(getResources(), modpackApi, this);
        ProgressKeeper.addTaskCountListener(mModItemAdapter);
        mOverlayTopCache = getResources().getDimension(R.dimen.fragment_padding_medium);

        mOverlay = view.findViewById(R.id.search_mod_overlay);
        mSearchEditText = view.findViewById(R.id.search_mod_edittext);
        mSearchProgressBar = view.findViewById(R.id.search_mod_progressbar);
        mRecyclerview = view.findViewById(R.id.search_mod_list);
        mStatusTextView = view.findViewById(R.id.search_mod_status_text);
        mFilterButton = view.findViewById(R.id.search_mod_filter);

        mDefaultTextColor = mStatusTextView.getTextColors();

        int span = 2;
        GridLayoutManager glm = new GridLayoutManager(getContext(), span);
        glm.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                return mModItemAdapter.isFooter(position) ? span : 1;
            }
        });
        mRecyclerview.setLayoutManager(glm);
        mRecyclerview.setAdapter(mModItemAdapter);
        net.paraguacraft.mobile.MouseWheel.attach(mRecyclerview);

        mRecyclerview.addOnScrollListener(mOverlayPositionListener);

        mSearchEditText.setOnEditorActionListener((v, actionId, event) -> {
            searchMods(mSearchEditText.getText().toString());
            mSearchEditText.clearFocus();
            return false;
        });

        mOverlay.post(()->{
           int overlayHeight = mOverlay.getHeight();
           mRecyclerview.setPadding(mRecyclerview.getPaddingLeft(),
                   mRecyclerview.getPaddingTop() + overlayHeight,
                   mRecyclerview.getPaddingRight(),
                   mRecyclerview.getPaddingBottom());
        });
        mFilterButton.setOnClickListener(v -> displayFilterDialog());

        LinearLayout types = view.findViewById(R.id.search_mod_types_row);
        if (types != null) {
            addTypeChip(types, "Mods", "mod", false);
            addTypeChip(types, "Resource packs", "resourcepack", false);
            addTypeChip(types, "Shaders", "shader", false);
            addTypeChip(types, "Datapacks", "datapack", false);
            addTypeChip(types, "Mundos", "world", false);
            addTypeChip(types, "Modpacks", "modpack", true);
        }
        TextView title = view.findViewById(R.id.search_mod_title);
        if (title != null) title.setText(storeTitle(mSearchFilters.projectType, mSearchFilters.isModpack));
        CheckBox instanceFilter = view.findViewById(R.id.search_mod_instance_filter);
        if (instanceFilter != null) {
            if (mInstanceMc != null && !mInstanceMc.isEmpty()) {
                instanceFilter.setVisibility(View.VISIBLE);
                String loader = mInstanceLoader != null ? " · " + mInstanceLoader : "";
                instanceFilter.setText("Solo esta instancia (" + mInstanceMc + loader + ")");
                instanceFilter.setOnCheckedChangeListener((b, checked) -> {
                    applyInstanceFilter(checked);
                    searchMods(mSearchEditText.getText() != null ? mSearchEditText.getText().toString() : "");
                });
            } else {
                instanceFilter.setVisibility(View.GONE);
            }
        }

        searchMods(null);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        ProgressKeeper.removeTaskCountListener(mModItemAdapter);
        mRecyclerview.removeOnScrollListener(mOverlayPositionListener);
    }

    @Override
    public void onSearchFinished() {
        mSearchProgressBar.setVisibility(View.GONE);
        mStatusTextView.setVisibility(View.GONE);
    }

    @Override
    public void onSearchError(int error) {
        mSearchProgressBar.setVisibility(View.GONE);
        mStatusTextView.setVisibility(View.VISIBLE);
        switch (error) {
            case ERROR_INTERNAL:
                mStatusTextView.setTextColor(Color.RED);
                mStatusTextView.setText(R.string.search_modpack_error);
                break;
            case ERROR_NO_RESULTS:
                mStatusTextView.setTextColor(mDefaultTextColor);
                mStatusTextView.setText(R.string.search_modpack_no_result);
                break;
        }
    }

    private void searchMods(String name) {
        mSearchProgressBar.setVisibility(View.VISIBLE);
        mSearchFilters.name = name == null ? "" : name;
        mModItemAdapter.performSearchQuery(mSearchFilters);
    }

    private void displayFilterDialog() {
        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setView(R.layout.dialog_mod_filters)
                .create();

        // setup the view behavior
        dialog.setOnShowListener(dialogInterface -> {
            TextView mSelectedVersion = dialog.findViewById(R.id.search_mod_selected_mc_version_textview);
            Button mSelectVersionButton = dialog.findViewById(R.id.search_mod_mc_version_button);
            Button mApplyButton = dialog.findViewById(R.id.search_mod_apply_filters);

            assert mSelectVersionButton != null;
            assert mSelectedVersion != null;
            assert mApplyButton != null;

            // Setup the expendable list behavior
            mSelectVersionButton.setOnClickListener(v -> VersionSelectorDialog.open(v.getContext(), true, (id, snapshot)-> mSelectedVersion.setText(id)));

            // Apply visually all the current settings
            mSelectedVersion.setText(mSearchFilters.mcVersion);

            // Apply the new settings
            mApplyButton.setOnClickListener(v -> {
                mSearchFilters.mcVersion = mSelectedVersion.getText().toString();
                searchMods(mSearchEditText.getText().toString());
                dialogInterface.dismiss();
            });
        });


        dialog.show();
    }

    private void addTypeChip(LinearLayout row, String label, String type, boolean modpack) {
        Button b = new Button(requireContext());
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(12);
        boolean active = mSearchFilters.isModpack == modpack
                && (modpack || type.equals(mSearchFilters.projectType != null ? mSearchFilters.projectType : "mod"));
        b.setAlpha(active ? 1f : 0.55f);
        b.setOnClickListener(v -> {
            mSearchFilters.isModpack = modpack;
            mSearchFilters.projectType = modpack ? "modpack" : type;
            net.paraguacraft.mobile.StoreInstall.pendingType = mSearchFilters.projectType;
            TextView title = requireView().findViewById(R.id.search_mod_title);
            if (title != null) title.setText(storeTitle(mSearchFilters.projectType, modpack));
            applyInstanceFilter(mSearchFilters.mcVersion != null);
            for (int i = 0; i < row.getChildCount(); i++) row.getChildAt(i).setAlpha(0.55f);
            v.setAlpha(1f);
            searchMods(mSearchEditText.getText() != null ? mSearchEditText.getText().toString() : "");
        });
        row.addView(b);
    }

    private static String storeTitle(String type, boolean modpack) {
        if (modpack || "modpack".equals(type)) return "Buscar modpacks";
        if ("resourcepack".equals(type)) return "Buscar paquetes de recursos";
        if ("shader".equals(type)) return "Buscar shaders";
        if ("datapack".equals(type)) return "Buscar datapacks";
        if ("world".equals(type)) return "Buscar mundos";
        return "Buscar mods";
    }

    private void applyInstanceFilter(boolean on) {
        if (on && mInstanceMc != null && !mInstanceMc.isEmpty()) {
            mSearchFilters.mcVersion = mInstanceMc;
            boolean modsOnly = !mSearchFilters.isModpack && "mod".equals(mSearchFilters.projectType);
            mSearchFilters.loader = modsOnly ? mInstanceLoader : null;
        } else {
            mSearchFilters.mcVersion = null;
            mSearchFilters.loader = null;
        }
    }
}
