package com.github.moyingshi.osc.tv.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.github.moyingshi.osc.tv.R;
import com.github.moyingshi.osc.tv.bean.Class;
import com.github.moyingshi.osc.tv.bean.Result;
import com.github.moyingshi.osc.tv.databinding.AdapterTypeBinding;
import com.github.moyingshi.osc.tv.glass.GlassSurface;
import com.github.moyingshi.osc.tv.utils.ResUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class TypeAdapter extends RecyclerView.Adapter<TypeAdapter.ViewHolder> {

    private final OnClickListener listener;
    private final List<Class> mItems;

    public TypeAdapter(OnClickListener listener) {
        this.listener = listener;
        this.mItems = new ArrayList<>();
    }

    public interface OnClickListener {

        void onItemClick(int position, Class item);
    }

    private Class home() {
        Class type = new Class();
        type.setTypeName(ResUtil.getString(R.string.vod_home));
        type.setTypeId("home");
        return type;
    }

    public void clear() {
        mItems.clear();
        notifyDataSetChanged();
    }

    public void addAll(Result result) {
        mItems.addAll(result.getTypes());
        if (!result.getList().isEmpty()) mItems.add(0, home());
        if (!mItems.isEmpty()) mItems.get(0).setSelected(true);
        notifyDataSetChanged();
    }

    public void setSelected(int position) {
        if (position < 0 || position >= mItems.size()) return;
        for (Class item : mItems) item.setSelected(false);
        mItems.get(position).setSelected(true);
        notifyItemRangeChanged(0, mItems.size());
    }

    public List<Class> getItems() {
        return Collections.unmodifiableList(mItems);
    }

    public Class get(int position) {
        return mItems.get(position);
    }

    @Override
    public int getItemCount() {
        return mItems.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        AdapterTypeBinding binding = AdapterTypeBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        if (GlassSurface.isEnabled()) {
            // Liquid glass: the chip refracts the content behind it. The
            // selected state keeps the primary fill (as the glass overlay),
            // the unselected state keeps the translucent black pill fill.
            // The chip background drawable also carried the padding, so the
            // text padding is set explicitly once the background is cleared.
            binding.glassSurface.setVisibility(View.VISIBLE);
            binding.glassSurface.setCornerRadiusDp(28f);
            int unselected = ContextCompat.getColorStateList(parent.getContext(), R.color.selector_item).getDefaultColor();
            int selected = GlassSurface.resolveColorAttr(parent.getContext(), androidx.appcompat.R.attr.colorPrimary);
            binding.glassSurface.setOverlay(unselected, selected);
            binding.text.setBackground(null);
            binding.text.setPadding(ResUtil.dp2px(12), ResUtil.dp2px(6), ResUtil.dp2px(12), ResUtil.dp2px(6));
            binding.getRoot().setForeground(GlassSurface.rippleForeground(parent.getContext(), 28f));
            binding.glassSurface.bindLive(binding.getRoot());
        }
        return new ViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        Class item = mItems.get(position);
        holder.binding.text.setText(item.getTypeName());
        holder.binding.text.setSelected(item.isSelected());
        if (GlassSurface.isEnabled()) holder.binding.glassSurface.setSelected(item.isSelected());
        holder.binding.text.setOnClickListener(v -> listener.onItemClick(position, item));
    }

    public class ViewHolder extends RecyclerView.ViewHolder {

        private final AdapterTypeBinding binding;

        ViewHolder(@NonNull AdapterTypeBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
