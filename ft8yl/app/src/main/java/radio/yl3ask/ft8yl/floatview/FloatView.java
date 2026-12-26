package radio.yl3ask.ft8yl.floatview;
/**
 * Main view of the FloatButton
 * @author BGY70Z
 * @date 2023-03-20
 */
import android.util.Log;

import android.annotation.SuppressLint;
import android.content.Context;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.constraintlayout.widget.ConstraintSet;
import androidx.constraintlayout.widget.Constraints;

import radio.yl3ask.ft8yl.ui.ToastMessage;

import java.util.ArrayList;


import android.view.ViewConfiguration;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.graphics.Insets;


import android.os.Build;


import android.content.res.Configuration;
public class FloatView extends ConstraintLayout {
    private static final String TAG = "FloatView";

    public enum FLOAT_BOARD {
        LEFT, RIGHT, TOP, BUTTON
    }


    private int parentViewHeight = 100;//parent view height
    private int parentViewWidth = 100;//parent view width
    private float mDownX = 0;
    private float mDownY = 0;
    private int lastLeft = 0;
    private int lastTop = 0;
	private boolean isDragging;
	private final int touchSlop;
	



    //------------float window properties--------------------
    private int buttonSize = 96;//button size
    private final ArrayList<FloatViewButton> buttons = new ArrayList<>();
    private boolean originalFromTop = false;//snap to top/bottom
    private int buttonBackgroundResourceId = -1;//button background
    private int buttonMargin = 0;//button margin within the float window
    private int floatMargin = 40;//float window distance from the edge
    private FLOAT_BOARD floatBoard = FLOAT_BOARD.RIGHT;
	
	private boolean locationInitialized = false;
	private static final int EDGE_SNAP_DP = 4;


    /**
     * Constructor; needs a size
     *
     * @param context    context
     * @param buttonSize button size (square)
     */
    public FloatView(@NonNull Context context, int buttonSize) {
        this(context);
		// minimum movement that starts a drag
		
		
        this.buttonSize = buttonSize;
		Log.d(TAG,"--------FloatView 1");
		
    }

    public FloatView(@NonNull Context context) {
        this(context, null);
		Log.d(TAG,"--------FloatView 2");
    }

    public FloatView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
		Log.d(TAG,"--------FloatView 3");
    }


    public FloatView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
		touchSlop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        initView();
		Log.d(TAG,"--------FloatView 4");
    }

    public FloatViewButton addButton(String name, int imageResourceId, OnClickListener onClickListener) {
		Log.d(TAG,"--------addButton 1");
        FloatViewButton floatViewButton=getButtonByName(name);
        if (floatViewButton==null){
            floatViewButton =addButton(View.generateViewId(), imageResourceId, onClickListener);
        }
        floatViewButton.setName(name);
        return floatViewButton;
    }

    public FloatViewButton addButton(int id, String name, int imageResourceId, OnClickListener onClickListener) {
		Log.d(TAG,"--------addButton 2");
        FloatViewButton floatViewButton=getButtonByName(name);
        if (floatViewButton==null){
            floatViewButton = addButton(id, imageResourceId, onClickListener);
        }
        floatViewButton.setName(name);
        return floatViewButton;
    }

    public FloatViewButton addButton(int id, int imageResourceId, OnClickListener onClickListener) {
		Log.d(TAG,"--------addButton 3");
        FloatViewButton imageButton = new FloatViewButton(getContext());
        //imageButton.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imageButton.setImageResource(imageResourceId);
        if (buttonBackgroundResourceId != -1) {
            imageButton.setBackgroundResource(buttonBackgroundResourceId);
        }
        imageButton.setId(id);
        imageButton.setOnClickListener(onClickListener);

        imageButton.setAlpha(0.5f);

        addView(imageButton);
        buttons.add(imageButton);
        resetView();

        return imageButton;
    }

    /**
     * Remove a button by name
     *
     * @param name button name
     */
    public void deleteButtonByName(String name) {
        for (int i = buttons.size() - 1; i >= 0; i--) {
            FloatViewButton floatViewButton = buttons.get(i);
            if (floatViewButton.getName().equals(name)) {
                buttons.remove(i);
                removeView(floatViewButton);
            }
            resetView();
        }
    }

    public void deleteButtonByIndex(int index) {
        if (buttons.size() > index && index > -1) {
            FloatViewButton floatViewButton = buttons.get(index);
            buttons.remove(index);
            removeView(floatViewButton);
            resetView();
        }
    }

    public FloatViewButton getButtonByName(String name) {
        for (FloatViewButton button : buttons) {
            if (button.getName().equals(name)) {
                return button;
            }
        }
        return null;
    }

    /**
     * Convert dp to pixels
     *
     * @param dp dp value
     * @return pixels
     */
    private int dpToPixel(int dp) {
         return (int) TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, dp, getResources().getDisplayMetrics());
//        return (int) (dp*getResources().getDisplayMetrics().density);
    }

    /**
     * Rebuild the buttons
     */
    public void resetView() {
		//Log.d(TAG,"--------Resetview"); 
        for (int i = 0; i < buttons.size(); i++) {
            //LayoutParams buttonLp = new LayoutParams(buttonSize, buttonSize);
            LayoutParams buttonLp = new LayoutParams(dpToPixel(buttonSize), dpToPixel(buttonSize));
            buttonLp.startToStart = ConstraintSet.PARENT_ID;
            buttonLp.endToEnd = ConstraintSet.PARENT_ID;
            buttonLp.leftMargin = buttonMargin;
            buttonLp.rightMargin = buttonMargin;
            if (i == 0) {
                buttonLp.topToTop = ConstraintSet.PARENT_ID;
                buttonLp.topMargin = buttonMargin;
            } else {
                buttonLp.topToBottom = buttons.get(i - 1).getId();
                buttonLp.topMargin = buttonMargin+dpToPixel(4);//small gap between buttons
            }
            if (i == buttons.size() - 1) {
                buttonLp.bottomToBottom = ConstraintSet.PARENT_ID;
                buttonLp.bottomMargin = buttonMargin;
            }
            buttons.get(i).setLayoutParams(buttonLp);
        }
		//adsorbLeftAndRight();	

    }

    @SuppressLint("ClickableViewAccessibility")
    private void initView() {
		Log.d(TAG,"--------initView ");
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);// LayoutParams.WRAP_CONTENT);
        lp.startToStart = ConstraintSet.PARENT_ID;//anchor only to the window's left and top
        lp.topToTop = ConstraintSet.PARENT_ID;
        this.setLayoutParams(lp);
		
		
    }

    public void initLocation() {
		Log.d(TAG,"--------initLocation(nowpara)");
		
		Log.d(TAG,"--------initLocation"+this.floatBoard);
        initLocation(this.floatBoard);
		
		
		// finally, snap to edge on the next message loop
		//post(() -> {
		//	if (originalFromLeft)  adsorbLeftAndRight();
		//	//if (originalFromTop)   adsorbTopAdnBottomByCoordinate();
		//});
    }


    /**
     * Initialize the float window position (right side by default).
     */
    public void initLocation(FLOAT_BOARD float_board) {
		Log.d(TAG,"--------initLocation FLOAT_BOARD");
        this.floatBoard = float_board;
        getParentViewHeightAndWidth();


		int width = parentViewWidth > 0 ? parentViewWidth
              : getResources().getDisplayMetrics().widthPixels;
		int height = parentViewHeight > 0 ? parentViewHeight
               : getResources().getDisplayMetrics().heightPixels;
		// get WindowInsetsCompat via ViewCompat
		WindowInsetsCompat wi = ViewCompat.getRootWindowInsets(this);
		
		//? wi.getInsets(WindowInsetsCompat.Type.systemBars()
		//			 | WindowInsetsCompat.Type.displayCutout())
		// navigationBars inset
		//? wi.getInsets(WindowInsetsCompat.Type.navigationBars()) 
		Insets sys = wi != null 
			? wi.getInsets(WindowInsetsCompat.Type.navigationBars() | WindowInsetsCompat.Type.displayCutout() ) 
			: Insets.NONE;
		// sys.left/right/top/bottom are the status bar, cutout and nav bar sizes (px)
		int insetLeft   = sys.left;
		int insetRight  = sys.right;
		int insetTop    = sys.top;
		int insetBottom = sys.bottom;	
	
		
		
		// floatMargin from dp to px
		int marginPx = dpToPixel(floatMargin);
		// Work out where the float view goes
		int centerY = (height - getMeasuredHeight()) / 2;
		
		
        switch (float_board) {
            case RIGHT:
				Log.d(TAG,"--------float_board RIGHT");
				// Placed for at least one button: an empty set has no size, and grows when it gets one.
				int buttonPixelHeight = dpToPixel(buttonMargin + buttonSize * Math.max(1, buttons.size()));
				centerY = (height - buttonPixelHeight) / 2;

				int safeRightInset = insetRight; // Android 15 may also report a cutout here
				
				
				int isLandscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 36 : 16;
				marginPx = dpToPixel(isLandscape);
				
				int xR = width - dpToPixel(buttonSize) - 2 * buttonMargin - safeRightInset - edgeSnapPx(); // keep a conservative 8 dp gap

				setLayoutLeftTop(xR, centerY);
				
				
                break;
            case LEFT:
				Log.d(TAG,"--------float_board LEFT");
                setLayoutLeftTop(floatMargin + 10
                        , (int) (height / 2f - dpToPixel(buttonMargin + buttonSize * buttons.size() )/2f));
				break;
            case TOP:
				Log.d(TAG,"--------float_board TOP");
                setLayoutLeftTop((int) (width / 2f - dpToPixel(buttonMargin - buttonSize) / 2f), floatMargin);
				break;
            case BUTTON:
				Log.d(TAG,"--------float_board BUTTON");
                setLayoutLeftTop((int) (width / 2f - dpToPixel(buttonMargin - buttonSize) / 2f)
                        , height - dpToPixel(floatMargin - buttonMargin * 2 - buttonSize * buttons.size()));
				break;
			default:
				break;
        }
		

    }

    /**
     * Get the parent view's height and width
     */
    private void getParentViewHeightAndWidth() {
        View view = (View) getParent();
        if (view != null) {
            parentViewHeight = view.getHeight();
            parentViewWidth = view.getWidth();
        }

    }

    public void setLayoutLeftTop(int left, int top) { // set the float window's top-left corner
        ConstraintLayout.LayoutParams layoutParams = new Constraints.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT
                , ViewGroup.LayoutParams.WRAP_CONTENT);
        layoutParams.topToTop = ConstraintSet.PARENT_ID;
        layoutParams.startToStart = ConstraintSet.PARENT_ID;
        layoutParams.leftMargin = left;
        layoutParams.topMargin = top;
        setLayoutParams(layoutParams);
		//setX(left);
    }

	/*
	@Override
	protected void onConfigurationChanged(Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
		Log.d(TAG, "Configuration changed → re-init location");

		// wait for layout before positioning so getMeasuredWidth() isn't 0
		postDelayed(() -> {
			initLocation(floatBoard);
		}, 300); // short delay to make sure layout is done
	}*/

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
		Log.d(TAG,"--------onInterceptTouchEvent");
        //switch (event.getAction()) {
		switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: //first finger touches the screen
                mDownX = event.getRawX();;
                mDownY = event.getRawY();
				isDragging = false;
                return false;
            case MotionEvent.ACTION_MOVE: //finger (touch point) moves on the screen
			    float dx = event.getRawX() - mDownX;
				float dy = event.getRawY() - mDownY;
				
				if (!isDragging) {
					// only a move past the threshold counts as a drag
					if (Math.hypot(dx, dy) > touchSlop) {
						isDragging = true;
						mDownX = event.getRawX();
						mDownY = event.getRawY();
						return true;   // past threshold, start intercepting
					} else {
						// below drag threshold: don't intercept, let the child view get the event
						return false;
					}
				}
				
                //offsetTopAndBottom((int) (event.getY() - mDownY));
                //offsetLeftAndRight((int) (event.getX() - mDownX));

                //lastLeft = getLeft();
                //lastTop = getTop();
                //setLayoutLeftTop(getLeft(), getTop());
				return false;


            case MotionEvent.ACTION_UP: //first finger leaves the screen
                //setLayoutLeftTop(lastLeft, lastTop);

                //adsorbTopAdnBottom();//snap top/bottom
                //adsorbLeftAndRight();//snap left/right
                //break;
            case MotionEvent.ACTION_CANCEL: //event cancelled by the system
				Log.d(TAG,"--------onInterceptTouchEvent ACTION_CANCEL");
				isDragging = false;
				 
				 
                 return false;

        }
        return super.onInterceptTouchEvent(event);
    }
	

	@Override
	public boolean onTouchEvent(MotionEvent event) {
		if (!isDragging) {
			// not dragging yet: don't consume the event
			return super.onTouchEvent(event);
		}
		
		switch (event.getActionMasked()) {

	
			case MotionEvent.ACTION_MOVE:
				// compute offset
				float newRawX = event.getRawX();
				float newRawY = event.getRawY();
				float deltaX = newRawX - mDownX;
				float deltaY = newRawY - mDownY;
				// update position (setX/Y only, no LayoutParams)
				float nextX = getX() + deltaX;
				float nextY = getY() + deltaY;
				// clamp to the parent
				View parent = (View) getParent();
				int pw = parent != null ? parent.getWidth() : getResources().getDisplayMetrics().widthPixels;
				int ph = parent != null ? parent.getHeight(): getResources().getDisplayMetrics().heightPixels;
				nextX = Math.max(0, Math.min(nextX, pw - getWidth()));
				nextY = Math.max(0, Math.min(nextY, ph - getHeight()));
				setX(nextX);
				setY(nextY);
				// update reference point
				mDownX = newRawX;
				mDownY = newRawY;
				return true;
			case MotionEvent.ACTION_UP:
			case MotionEvent.ACTION_CANCEL:
				// drag ended: snap animation, reset state, etc.
				isDragging = false;
				raised = 0; // dropped here: this is their place now
				keepAbove(floor);
				snapToEdge(); //snap to edge
				return true;
		}
		return super.onTouchEvent(event);
	}


	
	@Override
	protected void onAttachedToWindow() {
		Log.d(TAG,"--------onAttachedToWindow");
		super.onAttachedToWindow();
		//adsorbLeftAndRight();
		//initLocation();
		//post(() -> initLocation(floatBoard)); // align after layout completes
		if (!locationInitialized) {
			locationInitialized = true;
			post(() -> initLocation(floatBoard));
			
		}
		
		
		
	}
	
	
	


    private void adsorbTopAdnBottom() {
		 if (!originalFromTop) return;

		// 1. parent height (or screen height as fallback)
		View parent = (View) getParent();
		int parentHeight = parent != null
			? parent.getHeight()
			: getResources().getDisplayMetrics().heightPixels;

		// 2a. top safe inset: status bar + camera cutout
		WindowInsetsCompat wi = ViewCompat.getRootWindowInsets(this);
		Insets statusBars = wi != null
			? wi.getInsets(WindowInsetsCompat.Type.statusBars() 
						 | WindowInsetsCompat.Type.displayCutout())
			: Insets.NONE;
		int insetTop = statusBars.top;

		// 2b. bottom safe inset: nav bar
		Insets navBars = wi != null
			? wi.getInsets(WindowInsetsCompat.Type.navigationBars())
			: Insets.NONE;
		int insetBottom = navBars.bottom;

		// 3. dp -> px (floatMargin is in dp)
		int marginPx = dpToPixel(floatMargin);

		// 4. usable top and bottom edge Y
		int safeTop    = insetTop + marginPx;
		int safeBottom = parentHeight - insetBottom - getHeight() - marginPx;

		// 5. snap to top or bottom, split at the midpoint
		int midY     = (safeTop + safeBottom) / 2;
		int currentY = getTop();
		int targetY  = currentY < midY ? safeTop : safeBottom;

		// 6. only snap when the position actually changes
		if (Math.abs(currentY - targetY) > 0) {
			//setLayoutLeftTop(getLeft(), targetY);
		}
    }

    private void adsorbLeftAndRight() { //snap to edge
		Log.d(TAG,"---------------------adsorbLeftAndRight");
		//if (!originalFromLeft) return;

			// 1. actual parent width
			View parent = (View) getParent();
			int parentWidth = parent != null
				? parent.getWidth()
				: getResources().getDisplayMetrics().widthPixels;

			// 2. left/right system bar insets
			WindowInsetsCompat wi = ViewCompat.getRootWindowInsets(this);
			Insets sysBars = wi != null
				? wi.getInsets(WindowInsetsCompat.Type.systemBars())
				: Insets.NONE;
			int insetLeft  = sysBars.left;
			int insetRight = sysBars.right;

			// 3. the two safe snap X positions
			int xLeft  = insetLeft + floatMargin;
			int xRight = parentWidth - insetRight - getWidth() - floatMargin;

			// 4. snap to the nearer side
			int currentX = getLeft();
			Log.d(TAG,"---------------------currentX"+currentX);
			Log.d(TAG,"---------------------xLeft"+xLeft);
			Log.d(TAG,"---------------------xRight"+xRight);
			int targetX = Math.abs(currentX - xLeft) < Math.abs(currentX - xRight)
						  ? xLeft
						  : xRight;

			// 5. apply
			//Log.d("---------------------","getTop:"+getTop());
			//setLayoutLeftTop(targetX, getTop());
			Log.d(TAG,"---------------------setX(targetX)"+targetX);
			//setX(targetX);
    }


    public void setButtonBackgroundResourceId(int buttonBackgroundResourceId) {
        this.buttonBackgroundResourceId = buttonBackgroundResourceId;
        for (ImageButton button : this.buttons) {
            button.setBackgroundResource(buttonBackgroundResourceId);
        }
    }

    public void setButtonMargin(int buttonMargin) {
        this.buttonMargin = buttonMargin;
    }

    public FLOAT_BOARD getFloatBoard() {
        return floatBoard;
    }

    public void setFloatBoard(FLOAT_BOARD float_board) {
        this.floatBoard = float_board;
    }
	
	private float floor = Float.MAX_VALUE;
	private float raised = 0;

	/** Keeps the buttons on screen and above [floor] in the parent, and puts them back once it allows. */
	public void keepAbove(float floor) {
		this.floor = floor;
		View parent = (View) getParent();
		if (parent != null && parent.getHeight() > 0) floor = Math.min(floor, parent.getHeight());
		float home = getY() + raised;
		float y = Math.min(home, Math.max(0, floor - getHeight()));
		raised = home - y;
		setY(y);
	}

	private void snapToEdge() {
		View parent = (View) getParent();
		if (parent == null) return;

		int parentWidth = parent.getWidth();
		int viewWidth = getWidth();

		float centerX = getX() + viewWidth / 2f;

		float targetX;
		if (centerX < parentWidth / 2f) {
			// snap left
			targetX = dpToPixel(4);
			floatBoard = FLOAT_BOARD.LEFT;
		} else {
			// snap right
			targetX = parentWidth - viewWidth - edgeSnapPx();
			floatBoard = FLOAT_BOARD.RIGHT;
		}

		// animate so the snap feels sticky
		animate()
			.x(targetX)
			.setDuration(200)
			.start();
	}
	
	private int edgeSnapPx() {
		return dpToPixel(EDGE_SNAP_DP);
	}
	
	
	
}
