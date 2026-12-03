package com.github.moyingshi.osc.tv.ui.holder;

import androidx.annotation.NonNull;

import com.bumptech.glide.Glide;
import com.github.moyingshi.osc.tv.bean.Vod;
import com.github.moyingshi.osc.tv.databinding.AdapterVodRectBinding;
import com.github.moyingshi.osc.tv.ui.base.BaseVodHolder;
import com.github.moyingshi.osc.tv.ui.presenter.VodPresenter;
import com.github.moyingshi.osc.tv.utils.ImgUtil;

public class VodRectHolder extends BaseVodHolder {

    private final AdapterVodRectBinding binding;

    public VodRectHolder(@NonNull AdapterVodRectBinding binding, VodPresenter.OnClickListener listener) {
        super(binding.getRoot(), listener);
        this.binding = binding;
    }

    public VodRectHolder size(int[] size) {
        binding.image.getLayoutParams().height = size[1];
        binding.getRoot().getLayoutParams().width = size[0];
        return this;
    }

    @Override
    public void initView(Vod item) {
        binding.name.setText(item.getName());
        binding.year.setText(item.getYear());
        binding.site.setText(item.getSiteName());
        binding.remark.setText(item.getRemarks());
        binding.site.setVisibility(item.getSiteVisible());
        binding.year.setVisibility(item.getYearVisible());
        binding.name.setVisibility(item.getNameVisible());
        binding.remark.setVisibility(item.getRemarkVisible());
        bindClickItem(item);
        ImgUtil.load(item.getName(), item.getPic(), binding.image);
    }

    @Override
    public void unbind() {
        clearClickItem();
        Glide.with(binding.image.getContext().getApplicationContext()).clear(binding.image);
    }
}
